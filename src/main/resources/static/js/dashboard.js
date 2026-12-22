"use strict";

/* ==========================================
   NEXA BANK - SECURE BANKING DASHBOARD
   Version 4.0
   Live Accounts and Transaction Analytics
   ========================================== */

document.addEventListener("DOMContentLoaded", () => {

    const CONFIG = Object.freeze({
        LOGIN_URL: "/login.html",
        PROFILE_URL: "/api/user/me",
        DASHBOARD_URL: "/api/user/dashboard",
        CSRF_URL: "/api/auth/csrf",
        LOGOUT_URL: "/api/auth/logout",
        NOTIFICATIONS_URL: "/api/user/notifications",
        MARK_NOTIFICATIONS_URL: "/api/user/notifications/read-all",
        REQUEST_TIMEOUT: 15000,
        TOAST_DURATION: 4500,
        MOBILE_BREAKPOINT: 992
    });

    const $ = id => document.getElementById(id);

    const state = {
        user: null,
        dashboard: null,
        authenticated: false,
        balanceVisible: true,
        refreshing: false,
        loggingOut: false,
        sessionExpired: false,
        notificationsAvailable: false,
        notifications: [],
        markingNotifications: false,
        generation: 0,
        cashFlowChart: null,
        spendingChart: null
    };

    const activeRequests = new Set();

    const ALLOWED_PERIODS = [
        "7d", "30d", "90d", "1y"
    ];

    const COLORS = {
        deposit: "#8b5cf6",
        withdrawal: "#3b82f6",
        positive: "#22c55e",
        negative: "#ef4444",
        text: "#94a3b8"
    };

    /* ==========================================
       1. API ERROR
       ========================================== */

    class ApiError extends Error {

        constructor(message, status = 0) {
            super(message);
            this.name = "ApiError";
            this.status = status;
        }
    }

    /* ==========================================
       2. SAFE DOM UTILITIES
       ========================================== */

    function setText(id, value) {
        const element = $(id);

        if (element) {
            element.textContent = String(value ?? "--");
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

    function createElement(tag, className, text) {

        const element = document.createElement(tag);

        if (className) {
            element.className = className;
        }

        if (text !== undefined) {
            element.textContent = String(text);
        }

        return element;
    }

    function createIcon(className) {

        const icon = createElement("i", className);

        icon.setAttribute("aria-hidden", "true");

        return icon;
    }

    function setStatus(id, text, type = "neutral") {

        const element = $(id);

        if (!element) return;

        const types = [
            "neutral",
            "success",
            "active",
            "verified",
            "pending",
            "warning",
            "danger",
            "error",
            "frozen",
            "completed",
            "failed"
        ];

        element.classList.remove(
            ...types.map(item => `status-${item}`)
        );

        element.classList.add(
            `status-${types.includes(type) ? type : "neutral"}`
        );

        setText(id, text);
    }

    /* ==========================================
       3. MONEY VALIDATION AND FORMATTING
       ========================================== */

    const integerFormatter = new Intl.NumberFormat(
        "en-IN"
    );

    function toPaise(value) {

        if (
            typeof value !== "number" &&
            typeof value !== "string"
        ) {
            return null;
        }

        if (
            typeof value === "number" &&
            (
                !Number.isFinite(value) ||
                value < 0 ||
                value >= 2 ** 46
            )
        ) {
            return null;
        }

        const text = String(value).trim();

        if (!/^\d{1,19}(\.\d{1,2})?$/.test(text)) {
            return null;
        }

        const parts = text.split(".");

        const whole = BigInt(parts[0]);

        const fraction = BigInt(
            (parts[1] || "").padEnd(2, "0")
        );

        return whole * 100n + fraction;
    }

    function formatPaise(paise) {

        if (
            typeof paise !== "bigint" ||
            paise < 0n
        ) {
            return "--";
        }

        const rupees = paise / 100n;

        const fraction = String(
            paise % 100n
        ).padStart(2, "0");

        return `₹${integerFormatter.format(rupees)}.${fraction}`;
    }

    function formatCurrency(value) {
        return formatPaise(toPaise(value));
    }

    function chartNumber(value) {

        const paise = toPaise(value);

        if (
            paise === null ||
            paise > BigInt(Number.MAX_SAFE_INTEGER)
        ) {
            return null;
        }

        return Number(paise) / 100;
    }

    /* ==========================================
       4. DATE UTILITIES
       ========================================== */

    function formatDate(value) {

        if (!value) return "Unavailable";

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {
            return "Unavailable";
        }

        return new Intl.DateTimeFormat("en-IN", {
            day: "2-digit",
            month: "short",
            year: "numeric"
        }).format(date);
    }

    function formatDateTime(value) {

        if (!value) return "Unavailable";

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {
            return "Unavailable";
        }

        return new Intl.DateTimeFormat("en-IN", {
            dateStyle: "medium",
            timeStyle: "short"
        }).format(date);
    }

    function updateCurrentDate() {

        setText(
            "currentDate",

            new Intl.DateTimeFormat("en-IN", {
                weekday: "short",
                day: "numeric",
                month: "short",
                year: "numeric"
            }).format(new Date())
        );
    }

    /* ==========================================
       5. SECURE API REQUESTS
       ========================================== */

    async function requestJson(url, options = {}) {

        const controller = new AbortController();

        activeRequests.add(controller);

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

                signal: controller.signal,

                headers: {
                    Accept: "application/json",
                    ...(options.headers || {})
                }
            });

            const errors = {
                401: "Your session has expired.",
                403: "Access denied.",
                404: "Service not available.",
                429: "Too many requests. Try again later."
            };

            if (errors[response.status]) {

                throw new ApiError(
                    errors[response.status],
                    response.status
                );
            }

            if (response.status >= 500) {

                throw new ApiError(
                    "Server temporarily unavailable.",
                    response.status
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

            if (!response.ok) {

                throw new ApiError(
                    "Request could not be completed.",
                    response.status
                );
            }

            if (
                !data ||
                typeof data !== "object" ||
                Array.isArray(data)
            ) {

                throw new ApiError(
                    "Invalid server response."
                );
            }

            return data;

        } catch (error) {

            if (error instanceof ApiError) {
                throw error;
            }

            if (error.name === "AbortError") {

                throw new ApiError(
                    "Request cancelled or timed out.",
                    408
                );
            }

            throw new ApiError(
                "Unable to connect to NEXA BANK."
            );

        } finally {

            clearTimeout(timeout);

            activeRequests.delete(controller);
        }
    }

    /* ==========================================
       6. CSRF PROTECTION
       ========================================== */

    async function loadCsrfToken() {

        const data = await requestJson(
            CONFIG.CSRF_URL
        );

        if (
            typeof data.token !== "string" ||
            !data.token.trim() ||
            typeof data.headerName !== "string" ||
            data.headerName.toLowerCase() !== "x-csrf-token"
        ) {

            throw new ApiError(
                "Unable to initialize security protection."
            );
        }

        return {
            token: data.token,
            headerName: data.headerName
        };
    }

    async function securePost(url, body = null) {

        const generation = state.generation;

        const csrf = await loadCsrfToken();

        if (generation !== state.generation) {
            throw new ApiError("Request cancelled.", 408);
        }

        const options = {

            method: "POST",

            headers: {
                [csrf.headerName]: csrf.token
            }
        };

        if (body !== null) {

            options.headers["Content-Type"] =
                "application/json";

            options.body = JSON.stringify(body);
        }

        return requestJson(url, options);
    }

    /* ==========================================
       7. DASHBOARD MESSAGES
       ========================================== */

    function showMessage(message, type = "info") {

        const element = $("dashboardMessage");

        if (!element) return;

        element.classList.remove(
            "success",
            "error",
            "warning",
            "info"
        );

        element.classList.add(type);

        element.textContent = message;

        element.hidden = false;
    }

    function clearMessage() {

        setText("dashboardMessage", "");

        setHidden("dashboardMessage", true);
    }

    /* ==========================================
       8. TOAST NOTIFICATIONS
       ========================================== */

    function showToast(message, type = "info") {

        const container = $("toastContainer");

        if (!container) return;

        const icons = {
            success: "fa-solid fa-circle-check",
            error: "fa-solid fa-circle-exclamation",
            warning: "fa-solid fa-triangle-exclamation",
            info: "fa-solid fa-circle-info"
        };

        if (!Object.hasOwn(icons, type)) {
            type = "info";
        }

        const toast = createElement(
            "div",
            `toast ${type}`
        );

        const text = createElement(
            "span",
            "toast-message",
            message
        );

        const closeButton = createElement(
            "button",
            "toast-close"
        );

        closeButton.type = "button";

        closeButton.setAttribute(
            "aria-label",
            "Dismiss notification"
        );

        closeButton.appendChild(
            createIcon("fa-solid fa-xmark")
        );

        toast.append(
            createIcon(icons[type]),
            text,
            closeButton
        );

        while (container.children.length >= 4) {
            container.firstElementChild.remove();
        }

        container.appendChild(toast);

        const timer = setTimeout(
            () => toast.remove(),
            CONFIG.TOAST_DURATION
        );

        closeButton.addEventListener("click", () => {
            clearTimeout(timer);
            toast.remove();
        });
    }

    /* ==========================================
       9. RESPONSIVE SIDEBAR
       ========================================== */

    function openSidebar() {

        if (
            window.innerWidth >
            CONFIG.MOBILE_BREAKPOINT
        ) return;

        $("sidebar")?.classList.add("open");

        document.body.classList.add("sidebar-open");

        setHidden("sidebarOverlay", false);

        $("menuToggleBtn")?.setAttribute(
            "aria-expanded",
            "true"
        );

        $("closeSidebarBtn")?.focus();
    }

    function closeSidebar(restoreFocus = false) {

        const wasOpen =
            document.body.classList.contains(
                "sidebar-open"
            );

        $("sidebar")?.classList.remove("open");

        document.body.classList.remove("sidebar-open");

        setHidden("sidebarOverlay", true);

        $("menuToggleBtn")?.setAttribute(
            "aria-expanded",
            "false"
        );

        if (restoreFocus && wasOpen) {
            $("menuToggleBtn")?.focus();
        }
    }

    /* ==========================================
       10. PROFILE AND NOTIFICATION PANELS
       ========================================== */

    function closeProfilePanel() {

        setHidden("profilePanel", true);

        $("profileBtn")?.setAttribute(
            "aria-expanded",
            "false"
        );
    }

    function closeNotificationPanel() {

        setHidden("notificationPanel", true);

        $("notificationBtn")?.setAttribute(
            "aria-expanded",
            "false"
        );
    }

    function toggleProfilePanel() {

        if (!state.authenticated) return;

        const panel = $("profilePanel");

        if (!panel) return;

        const shouldOpen = panel.hidden;

        closeNotificationPanel();

        setHidden("profilePanel", !shouldOpen);

        $("profileBtn")?.setAttribute(
            "aria-expanded",
            String(shouldOpen)
        );
    }

    function toggleNotificationPanel() {

        if (!state.authenticated) return;

        const panel = $("notificationPanel");

        if (!panel) return;

        const shouldOpen = panel.hidden;

        closeProfilePanel();

        setHidden("notificationPanel", !shouldOpen);

        $("notificationBtn")?.setAttribute(
            "aria-expanded",
            String(shouldOpen)
        );
    }

    /* ==========================================
       11. USER PROFILE UTILITIES
       ========================================== */

    function getInitials(name) {

        if (typeof name !== "string") {
            return "U";
        }

        return name.trim()
            .split(/\s+/)
            .filter(Boolean)
            .slice(0, 2)
            .map(part => Array.from(part)[0])
            .join("")
            .toUpperCase() || "U";
    }

    function maskMobile(mobile) {

        if (typeof mobile !== "string") {
            return "Unavailable";
        }

        const digits = mobile.replace(/\D/g, "");

        if (digits.length < 10) {
            return "Unavailable";
        }

        return "+91******" + digits.slice(-4);
    }

    function maskEmail(email) {

        if (typeof email !== "string") {
            return "Unavailable";
        }

        const separator = email.indexOf("@");

        if (separator <= 0) {
            return "Unavailable";
        }

        return email.charAt(0) +
            "***" +
            email.substring(separator);
    }

    /* ==========================================
       12. RENDER USER PROFILE
       ========================================== */


    // NEXA DASHBOARD PROFILE PHOTO

    let dashboardPhotoGeneration = 0;

    async function loadDashboardProfilePhoto(user) {

        const generation = ++dashboardPhotoGeneration;

        const sessionGeneration = state.generation;

        const initials = getInitials(user.fullName);

        function isCurrentPhotoRequest() {

            return (

                generation === dashboardPhotoGeneration &&

                sessionGeneration === state.generation &&

                state.authenticated === true &&

                state.user === user &&

                !state.loggingOut &&

                !state.sessionExpired

            );

        }

        try {

            const profile = await requestJson("/api/profile/me");

            if (!isCurrentPhotoRequest()) return;

            if (
                profile.success !== true ||
                profile.profilePhotoAvailable !== true
            ) {
                return;
            }

            const photoUrl =
                "/api/profile/photo?v=" +
                encodeURIComponent(
                    String(profile.profileVersion) +
                    "-" +
                    String(Date.now())
                );

            const photo = new Image();

            photo.referrerPolicy = "no-referrer";

            photo.onload = () => {

                if (!isCurrentPhotoRequest()) return;

                [
                    "profileAvatar",
                    "profilePanelAvatar"

                ].forEach(id => {

                    const avatar = $(id);

                    if (!avatar) return;

                    const image = photo.cloneNode();

                    image.alt = "";

                    image.className =
                        "dashboard-profile-photo";

                    image.onerror = () => {

                        if (
                            isCurrentPhotoRequest() &&
                            image.parentNode === avatar
                        ) {

                            avatar.textContent = initials;

                        }

                    };

                    avatar.replaceChildren(image);

                });

            };

            photo.onerror = () => {

                if (!isCurrentPhotoRequest()) return;

                setText("profileAvatar", initials);

                setText("profilePanelAvatar", initials);

            };

            photo.src = photoUrl;

        } catch {

            if (!isCurrentPhotoRequest()) return;

            setText("profileAvatar", initials);

            setText("profilePanelAvatar", initials);

        }

    }

    // END OF NEXA DASHBOARD PROFILE PHOTO

    function renderUserProfile(user) {

        const fullName = user.fullName;

        const initials = getInitials(fullName);

        const firstName =
            fullName.trim().split(/\s+/)[0];

        const role = user.role === "ADMIN"
            ? "Administrator"
            : "Customer";

        const maskedMobile =
            user.maskedMobile ||
            maskMobile(user.mobile);

        const maskedEmail =
            user.maskedEmail ||
            maskEmail(user.email);

        setText("profileName", fullName);
        setText("profilePanelName", fullName);
        setText("welcomeName", firstName);
        setText("profileRole", role);

        setText("profileAvatar", initials);
        setText("profilePanelAvatar", initials);
        loadDashboardProfilePhoto(user);

        setText("profileEmail", maskedEmail);
        setText("profileMobile", maskedMobile);

        setText("maskedMobile", maskedMobile);
        setText("maskedEmail", maskedEmail);

        setText(
            "mobileVerificationStatus",

            user.mobileVerified === true
                ? "Mobile number verified"
                : "Mobile verification not required for login"
        );

        setText(
            "emailVerificationStatus",
            "Email address verified"
        );

        setStatus(
            "mobileStatus",

            user.mobileVerified === true
                ? "Verified"
                : "Not verified (Optional)",

            user.mobileVerified === true
                ? "success"
                : "neutral"
        );

        setStatus(
            "emailStatus",
            "Verified",
            "success"
        );

        setStatus(
            "sessionStatus",
            "Active",
            "success"
        );

        setText(
            "sidebarSecurityStatus",
            "Email verified | Secure session"
        );

        setText(
            "lastLoginTime",
            formatDateTime(user.lastLogin)
        );

        setHidden(
            "adminNavigation",
            user.role !== "ADMIN"
        );

        setHidden("adminDashboardLink", true);
    }

    /* ==========================================
       13. AUTHENTICATED PROFILE API
       ========================================== */

    async function loadUserProfile(generation) {

        const data = await requestJson(
            CONFIG.PROFILE_URL
        );

        if (generation !== state.generation) {
            return false;
        }

        const user = data.user || data;

        if (data.authenticated === false) {

            throw new ApiError(
                "Authentication required.",
                401
            );
        }

        if (
            data.success !== true ||
            data.authenticated !== true ||
            typeof user.fullName !== "string" ||
            !user.fullName.trim() ||
            !["USER", "ADMIN"].includes(user.role)
        ) {

            throw new ApiError(
                "Invalid authenticated profile response."
            );
        }

        if (
            user.emailVerified !== true ||
            user.termsAccepted !== true ||
            user.accountStatus !== "ACTIVE"
        ) {

            throw new ApiError(
                "Account access is unavailable.",
                403
            );
        }

        state.user = user;

        state.authenticated = true;

        renderUserProfile(user);

        return true;
    }

    /* ==========================================
       14. DASHBOARD RESPONSE VALIDATION
       ========================================== */

    function validateDashboard(data, period) {

        if (data.authenticated === false) {

            throw new ApiError(
                "Authentication required.",
                401
            );
        }

        if (
            data.success !== true ||
            data.authenticated !== true ||
            data.bankingAvailable !== true ||
            !data.dashboard
        ) {

            throw new ApiError(
                "Financial dashboard unavailable."
            );
        }

        const dashboard = data.dashboard;

        const summary = dashboard.summary;

        const accounts = dashboard.accountSummary;

        const availability = dashboard.availability;

        if (
            dashboard.currency !== "INR" ||
            dashboard.period !== period ||
            !summary ||
            !accounts ||
            !availability ||
            accounts.currency !== "INR"
        ) {

            throw new ApiError(
                "Invalid financial dashboard response."
            );
        }

        const totalBalance = toPaise(
            summary.totalBalance
        );

        const savingsBalance = toPaise(
            summary.totalSavings
        );

        const accountTotal = toPaise(
            accounts.totalBalance
        );

        const accountSavings = toPaise(
            accounts.savingsBalance
        );

        const accountCurrent = toPaise(
            accounts.currentBalance
        );

        if (
            totalBalance === null ||
            savingsBalance === null ||
            accountTotal === null ||
            accountSavings === null ||
            accountCurrent === null ||
            totalBalance !== accountTotal ||
            savingsBalance !== accountSavings ||
            accountSavings + accountCurrent !== accountTotal
        ) {

            throw new ApiError(
                "Invalid account balance information."
            );
        }

        const countFields = [
            "totalAccounts",
            "activeAccounts",
            "frozenAccounts",
            "closedAccounts",
            "savingsAccounts",
            "currentAccounts"
        ];

        for (const field of countFields) {

            if (
                !Number.isSafeInteger(accounts[field]) ||
                accounts[field] < 0
            ) {

                throw new ApiError(
                    "Invalid account summary."
                );
            }
        }

        if (
            accounts.activeAccounts +
            accounts.frozenAccounts +
            accounts.closedAccounts !== accounts.totalAccounts ||

            accounts.savingsAccounts +
            accounts.currentAccounts !== accounts.totalAccounts
        ) {

            throw new ApiError(
                "Inconsistent account summary."
            );
        }

        if (
            availability.deposits === true &&
            toPaise(summary.monthlyIncome) === null
        ) {

            throw new ApiError(
                "Invalid monthly deposit total."
            );
        }

        if (
            availability.withdrawals === true &&
            toPaise(summary.monthlyExpenses) === null
        ) {

            throw new ApiError(
                "Invalid monthly withdrawal total."
            );
        }

        if (
            availability.transactions === true &&
            !Array.isArray(dashboard.recentTransactions)
        ) {

            throw new ApiError(
                "Invalid transaction history."
            );
        }

        if (
            availability.analytics === true &&
            (
                !Array.isArray(dashboard.cashFlow) ||
                !Array.isArray(dashboard.spendingBreakdown)
            )
        ) {

            throw new ApiError(
                "Invalid financial analytics."
            );
        }

        return dashboard;
    }

    /* ==========================================
       15. LOAD LIVE DASHBOARD DATA
       ========================================== */

    async function loadDashboardData(generation) {

        const selectedPeriod =
            $("analyticsPeriod")?.value || "30d";

        const period =
            ALLOWED_PERIODS.includes(selectedPeriod)
                ? selectedPeriod
                : "30d";

        try {

            const data = await requestJson(

                CONFIG.DASHBOARD_URL +
                "?period=" +
                encodeURIComponent(period)
            );

            if (generation !== state.generation) {
                return;
            }

            state.dashboard = validateDashboard(
                data,
                period
            );

        } catch (error) {

            if (generation !== state.generation) {
                return;
            }

            if (
                error.status === 401 ||
                error.status === 403
            ) {
                throw error;
            }

            state.dashboard = null;
        }
    }

    /* ==========================================
       16. LIVE FINANCIAL SUMMARY
       ========================================== */

    function renderFinancialSummary() {

        const dashboard = state.dashboard;

        const summary = dashboard?.summary || {};

        const availability =
            dashboard?.availability || {};

        const values = [

            [
                "totalBalance",
                formatCurrency(summary.totalBalance)
            ],

            [
                "monthlyIncome",

                availability.deposits === true
                    ? formatCurrency(summary.monthlyIncome)
                    : "--"
            ],

            [
                "monthlyExpenses",

                availability.withdrawals === true
                    ? formatCurrency(summary.monthlyExpenses)
                    : "--"
            ],

            [
                "totalSavings",
                formatCurrency(summary.totalSavings)
            ]
        ];

        values.forEach(([id, value]) => {

            setText(
                id,

                state.balanceVisible
                    ? value
                    : "₹ ••••••"
            );
        });

        setText(
            "incomeComparison",

            !state.balanceVisible
                ? "Hidden"

                : availability.deposits === true
                    ? summary.incomeComparison ||
                        "No comparison available"
                    : "Deposit data unavailable"
        );

        setText(
            "expenseComparison",

            !state.balanceVisible
                ? "Hidden"

                : availability.withdrawals === true
                    ? summary.expenseComparison ||
                        "No comparison available"
                    : "Withdrawal data unavailable"
        );
    }

    /* ==========================================
       17. BALANCE VISIBILITY
       ========================================== */

    function toggleBalanceVisibility() {

        if (!state.authenticated) return;

        state.balanceVisible =
            !state.balanceVisible;

        renderFinancialSummary();

        renderDashboardDetails();

        $("balanceVisibilityIcon")?.classList.toggle(
            "fa-eye",
            state.balanceVisible
        );

        $("balanceVisibilityIcon")?.classList.toggle(
            "fa-eye-slash",
            !state.balanceVisible
        );

        $("toggleBalanceBtn")?.setAttribute(
            "aria-pressed",
            String(!state.balanceVisible)
        );

        $("toggleBalanceBtn")?.setAttribute(
            "aria-label",

            state.balanceVisible
                ? "Hide account balance"
                : "Show account balance"
        );
    }

    /* ==========================================
       18. EMPTY STATE
       ========================================== */

    function createEmptyState(iconClass, message) {

        const container = createElement(
            "div",
            "empty-state"
        );

        container.append(

            createIcon(iconClass),

            createElement(
                "p",
                "",
                message
            )
        );

        return container;
    }

    /* ==========================================
       19. VIRTUAL DEBIT CARD
       ========================================== */

    function renderDebitCard(card) {

        if (!card || card.issued !== true) {

            setText(
                "debitCardNumber",
                "•••• •••• •••• ••••"
            );

            setText(
                "cardHolderName",
                "NOT ISSUED"
            );

            setText("cardExpiry", "--/--");

            setStatus(
                "cardStatus",
                "Not issued",
                "neutral"
            );

            return;
        }

        const lastFour =

            typeof card.lastFour === "string" &&
            /^\d{4}$/.test(card.lastFour)

                ? card.lastFour
                : "••••";

        setText(
            "debitCardNumber",
            `•••• •••• •••• ${lastFour}`
        );

        setText(
            "cardHolderName",
            card.holderName || "Unavailable"
        );

        const expiry =

            typeof card.expiry === "string" &&
            /^(0[1-9]|1[0-2])\/\d{2}$/.test(card.expiry)

                ? card.expiry
                : "--/--";

        setText("cardExpiry", expiry);

        const statuses = {
            ACTIVE: ["Active", "success"],
            FROZEN: ["Frozen", "warning"],
            BLOCKED: ["Blocked", "danger"],
            EXPIRED: ["Expired", "danger"]
        };

        const status = Object.hasOwn(
            statuses,
            card.status
        )

            ? statuses[card.status]
            : ["Unavailable", "neutral"];

        setStatus(
            "cardStatus",
            status[0],
            status[1]
        );
    }

    /* ==========================================
       20. RECENT TRANSACTION HISTORY
       ========================================== */

    function renderTransactions(transactions = []) {

        const table = $("transactionTableBody");

        if (!table) return;

        table.replaceChildren();

        const available =
            state.dashboard?.availability?.transactions === true;

        const validTransactions = Array.isArray(transactions)

            ? transactions.filter(transaction =>

                transaction &&
                ["DEPOSIT", "WITHDRAWAL"].includes(
                    transaction.type
                ) &&
                transaction.status === "COMPLETED" &&
                toPaise(transaction.amount) !== null &&
                toPaise(transaction.amount) > 0n

            ).slice(0, 10)

            : [];

        if (
            !available ||
            validTransactions.length === 0
        ) {

            const row = createElement("tr");

            const cell = createElement("td");

            cell.colSpan = 4;

            cell.appendChild(
                createEmptyState(

                    "fa-solid fa-receipt",

                    available
                        ? "No completed transactions available."
                        : "Transaction history unavailable."
                )
            );

            row.appendChild(cell);

            table.appendChild(row);

            return;
        }

        validTransactions.forEach(transaction => {

            const row = createElement("tr");

            const descriptionCell =
                createElement("td");

            const info = createElement(
                "div",
                "transaction-info"
            );

            const isDeposit =
                transaction.type === "DEPOSIT";

            const iconBox = createElement(
                "div",

                "transaction-icon " +
                (isDeposit ? "green" : "red")
            );

            iconBox.appendChild(
                createIcon(

                    isDeposit
                        ? "fa-solid fa-arrow-down"
                        : "fa-solid fa-arrow-up"
                )
            );

            const details = createElement("div");

            const defaultDescription =

                isDeposit
                    ? "Deposit Money"
                    : "Withdrawal Money";

            const accountType =

                transaction.accountType === "SAVINGS"
                    ? "Savings Account"

                    : transaction.accountType === "CURRENT"
                        ? "Current Account"
                        : "Bank Account";

            const maskedAccountNumber =

                typeof transaction.maskedAccountNumber === "string" &&
                /^XXXX XXXX \d{4}$/.test(
                    transaction.maskedAccountNumber
                )

                    ? transaction.maskedAccountNumber
                    : "";

            const categoryText =

                accountType +
                (
                    maskedAccountNumber
                        ? " • " + maskedAccountNumber
                        : ""
                );

            details.append(

                createElement(
                    "span",
                    "transaction-name",
                    transaction.description ||
                        defaultDescription
                ),

                createElement(
                    "span",
                    "transaction-category",
                    categoryText
                )
            );

            info.append(iconBox, details);

            descriptionCell.appendChild(info);

            const dateCell = createElement(
                "td",
                "",
                formatDate(transaction.createdAt)
            );

            dateCell.title =
                formatDateTime(transaction.createdAt);

            const formattedAmount =

                !state.balanceVisible

                    ? "₹ ••••••"

                    : (isDeposit ? "+" : "−") +
                        formatCurrency(transaction.amount);

            const amountCell = createElement(

                "td",

                isDeposit
                    ? "amount-credit"
                    : "amount-debit",

                formattedAmount
            );

            const statusCell = createElement("td");

            const statusBadge = createElement(
                "span",
                "status-success",
                "Completed"
            );

            statusCell.appendChild(statusBadge);

            row.append(
                descriptionCell,
                dateCell,
                amountCell,
                statusCell
            );

            table.appendChild(row);
        });
    }

    /* ==========================================
       21. CHART UTILITIES
       ========================================== */

    function destroyCharts() {

        state.cashFlowChart?.destroy();

        state.spendingChart?.destroy();

        state.cashFlowChart = null;

        state.spendingChart = null;
    }

    function chartAvailable() {

        return typeof window.Chart === "function";
    }

    function chartAnimation() {

        return window.matchMedia(
            "(prefers-reduced-motion: reduce)"
        ).matches

            ? false
            : { duration: 500 };
    }

    function setChartMessage(id, message) {

        const container = $(id);

        if (!container) return;

        const paragraph =
            container.querySelector("p");

        if (paragraph) {
            paragraph.textContent = message;
        } else {
            container.textContent = message;
        }
    }

    /* ==========================================
       22. LIVE CASH FLOW CHART
       ========================================== */

    function renderCashFlow(data = []) {

        state.cashFlowChart?.destroy();

        state.cashFlowChart = null;

        setHidden("cashFlowChart", true);

        setHidden("cashFlowEmpty", false);

        if (!state.balanceVisible) {

            setChartMessage(
                "cashFlowEmpty",
                "Financial amounts are hidden."
            );

            return;
        }

        if (
            state.dashboard?.availability?.analytics !== true
        ) {

            setChartMessage(
                "cashFlowEmpty",
                "Cash flow analytics unavailable."
            );

            return;
        }

        const canvas = $("cashFlowChart");

        if (!chartAvailable() || !canvas) {

            setChartMessage(
                "cashFlowEmpty",
                "Chart library could not be loaded."
            );

            return;
        }

        if (!Array.isArray(data) || !data.length) {

            setChartMessage(
                "cashFlowEmpty",
                "No cash flow data available."
            );

            return;
        }

        const validData = data.filter(item =>

            item &&
            typeof item.label === "string" &&
            chartNumber(item.income) !== null &&
            chartNumber(item.expenses) !== null

        ).slice(0, 366);

        if (
            !validData.length ||
            validData.length !== data.length
        ) {

            setChartMessage(
                "cashFlowEmpty",
                "Cash flow data could not be displayed."
            );

            return;
        }

        setHidden("cashFlowEmpty", true);

        setHidden("cashFlowChart", false);

        try {

            state.cashFlowChart = new window.Chart(

                canvas,

                {
                    type: "bar",

                    data: {

                        labels: validData.map(
                            item => item.label
                        ),

                        datasets: [

                            {
                                label: "Deposits",

                                data: validData.map(
                                    item => chartNumber(item.income)
                                ),

                                backgroundColor: COLORS.deposit,

                                borderRadius: 5,

                                maxBarThickness: 32
                            },

                            {
                                label: "Withdrawals",

                                data: validData.map(
                                    item => chartNumber(item.expenses)
                                ),

                                backgroundColor: COLORS.withdrawal,

                                borderRadius: 5,

                                maxBarThickness: 32
                            }
                        ]
                    },

                    options: {

                        responsive: true,

                        maintainAspectRatio: false,

                        animation: chartAnimation(),

                        interaction: {
                            mode: "index",
                            intersect: false
                        },

                        plugins: {

                            legend: {
                                display: false
                            },

                            tooltip: {

                                callbacks: {

                                    label(context) {

                                        const item =
                                            validData[context.dataIndex];

                                        const value =

                                            context.datasetIndex === 0
                                                ? item.income
                                                : item.expenses;

                                        return context.dataset.label +
                                            ": " +
                                            formatCurrency(value);
                                    }
                                }
                            }
                        },

                        scales: {

                            x: {

                                grid: {
                                    display: false
                                },

                                ticks: {
                                    color: COLORS.text,
                                    maxTicksLimit: 8
                                }
                            },

                            y: {

                                beginAtZero: true,

                                grid: {
                                    color: "rgba(148,163,184,0.12)"
                                },

                                ticks: {

                                    color: COLORS.text,

                                    callback(value) {

                                        return "₹" +
                                            new Intl.NumberFormat(
                                                "en-IN",
                                                {
                                                    notation: "compact",
                                                    maximumFractionDigits: 1
                                                }
                                            ).format(value);
                                    }
                                }
                            }
                        }
                    }
                }
            );

        } catch {

            window.Chart.getChart?.(canvas)?.destroy();

            state.cashFlowChart = null;

            setHidden("cashFlowChart", true);

            setHidden("cashFlowEmpty", false);

            setChartMessage(
                "cashFlowEmpty",
                "Unable to display cash flow chart."
            );
        }
    }

    /* ==========================================
       23. TRANSACTION BREAKDOWN CHART
       ========================================== */

    function renderSpendingChart(data = []) {

        state.spendingChart?.destroy();

        state.spendingChart = null;

        $("spendingLegend")?.replaceChildren();

        setHidden("spendingChart", true);

        setHidden("spendingChartEmpty", false);

        if (!state.balanceVisible) {

            setChartMessage(
                "spendingChartEmpty",
                "Financial amounts are hidden."
            );

            return;
        }

        if (
            state.dashboard?.availability?.analytics !== true
        ) {

            setChartMessage(
                "spendingChartEmpty",
                "Transaction breakdown unavailable."
            );

            return;
        }

        const canvas = $("spendingChart");

        if (!chartAvailable() || !canvas) {

            setChartMessage(
                "spendingChartEmpty",
                "Chart library could not be loaded."
            );

            return;
        }

        if (!Array.isArray(data) || !data.length) {

            setChartMessage(
                "spendingChartEmpty",
                "No transactions in this period."
            );

            return;
        }

        const validData = data.filter(item =>

            item &&
            ["Deposits", "Withdrawals"].includes(
                item.category
            ) &&
            chartNumber(item.amount) !== null &&
            chartNumber(item.amount) > 0

        );

        if (
            !validData.length ||
            validData.length !== data.length
        ) {

            setChartMessage(
                "spendingChartEmpty",
                "Transaction breakdown could not be displayed."
            );

            return;
        }

        const total = validData.reduce(

            (sum, item) =>
                sum + toPaise(item.amount),

            0n
        );

        const categoryColor = category =>

            category === "Deposits"
                ? COLORS.positive
                : COLORS.negative;

        setHidden("spendingChartEmpty", true);

        setHidden("spendingChart", false);

        try {

            state.spendingChart = new window.Chart(

                canvas,

                {
                    type: "doughnut",

                    data: {

                        labels: validData.map(
                            item => item.category
                        ),

                        datasets: [

                            {
                                data: validData.map(
                                    item => chartNumber(item.amount)
                                ),

                                backgroundColor: validData.map(
                                    item => categoryColor(item.category)
                                ),

                                borderColor: "#141d30",

                                borderWidth: 3,

                                hoverOffset: 5
                            }
                        ]
                    },

                    options: {

                        responsive: true,

                        maintainAspectRatio: false,

                        cutout: "72%",

                        animation: chartAnimation(),

                        plugins: {

                            legend: {
                                display: false
                            },

                            tooltip: {

                                callbacks: {

                                    label(context) {

                                        const item =
                                            validData[context.dataIndex];

                                        return item.category +
                                            ": " +
                                            formatCurrency(item.amount);
                                    }
                                }
                            }
                        }
                    }
                }
            );

            validData.forEach(item => {

                const amount = toPaise(item.amount);

                const percentage =

                    total > 0n

                        ? Number(
                            (amount * 10000n + total / 2n) / total
                        ) / 100

                        : 0;

                const row = createElement(
                    "div",
                    "spending-legend-item"
                );

                row.append(

                    createElement(
                        "span",
                        "",
                        `${item.category} (${percentage.toFixed(2)}%)`
                    ),

                    createElement(
                        "strong",
                        "",
                        formatCurrency(item.amount)
                    )
                );

                $("spendingLegend")?.appendChild(row);
            });

        } catch {

            window.Chart.getChart?.(canvas)?.destroy();

            state.spendingChart = null;

            setHidden("spendingChart", true);

            setHidden("spendingChartEmpty", false);

            $("spendingLegend")?.replaceChildren();

            setChartMessage(
                "spendingChartEmpty",
                "Unable to display transaction breakdown."
            );
        }
    }

    /* ==========================================
       24. RENDER DASHBOARD DETAILS
       ========================================== */

    function renderDashboardDetails() {

        const dashboard = state.dashboard || {};

        renderDebitCard(

            dashboard.availability?.cards === true

                ? dashboard.debitCard

                : null
        );

        renderTransactions(
            dashboard.recentTransactions || []
        );

        renderCashFlow(
            dashboard.cashFlow || []
        );

        renderSpendingChart(
            dashboard.spendingBreakdown || []
        );
    }

    /* ==========================================
       25. SERVICE AVAILABILITY
       ========================================== */

    function disableUnavailableFeatures() {

        document.querySelectorAll(
            "button[data-feature]"
        ).forEach(button => {

            button.disabled = true;
        });

        const unavailableButtons = [
            "welcomeTransferBtn",
            "quickTransferBtn",
            "quickDepositBtn",
            "quickWithdrawBtn",
            "quickStatementBtn",
            "quickCardBtn",
            "cardOptionsBtn",
            "freezeCardBtn",
            "cardDetailsBtn",
            "viewTransactionsBtn",
            "profileSettingsBtn",
            "transferSubmitBtn",
            "confirmTransferBtn"
        ];

        unavailableButtons.forEach(id => {
            setDisabled(id, true);
        });

        setDisabled("transferFields", true);

        setText(
            "transferAvailability",
            "Money transfer service is not available yet."
        );
    }

    function updateServiceAvailability() {

        const availability =
            state.dashboard?.availability || {};

        const ready =

            state.authenticated &&
            !state.loggingOut &&
            !state.sessionExpired &&
            !state.refreshing;

        setDisabled(
            "analyticsPeriod",

            !ready ||
            availability.analytics !== true
        );

        const transactionLinks = [

            ["depositNavLink", "deposits"],
            ["welcomeDepositLink", "deposits"],
            ["quickDepositLink", "deposits"],

            ["withdrawNavLink", "withdrawals"],
            ["quickWithdrawLink", "withdrawals"]
        ];

        transactionLinks.forEach(([id, feature]) => {

            const link = $(id);

            if (!link) return;

            const enabled =

                ready &&
                availability[feature] === true;

            if (enabled) {

                link.removeAttribute("aria-disabled");

                link.removeAttribute("tabindex");

            } else {

                link.setAttribute(
                    "aria-disabled",
                    "true"
                );

                link.setAttribute("tabindex", "-1");
            }
        });
    }

    function renderAccountMessage() {

        const dashboard = state.dashboard;

        if (!dashboard) {

            showMessage(

                "Financial dashboard is temporarily unavailable. " +
                "Please refresh or visit My Accounts.",

                "warning"
            );

            return;
        }

        if (dashboard.accountSummary.totalAccounts === 0) {

            showMessage(

                "You do not have a bank account yet. " +
                "Visit My Accounts to create your first account.",

                "info"
            );

            return;
        }

        if (dashboard.accountSummary.activeAccounts === 0) {

            showMessage(

                "You do not have an active bank account. " +
                "Visit My Accounts to review account status.",

                "warning"
            );

            return;
        }

        if (dashboard.availability.analytics !== true) {

            showMessage(
                "Financial analytics is temporarily unavailable.",
                "info"
            );

            return;
        }

        clearMessage();
    }

    /* ==========================================
       26. BANKING NAVIGATION
       ========================================== */

    function configureBankingNavigation() {

        const links = [

            ["myAccountsLink", "/accounts.html", null],

            ["welcomeAccountsLink", "/accounts.html", null],

            ["depositNavLink", "/deposit.html", "deposits"],

            ["welcomeDepositLink", "/deposit.html", "deposits"],

            ["quickDepositLink", "/deposit.html", "deposits"],

            ["withdrawNavLink", "/withdraw.html", "withdrawals"],

            ["quickWithdrawLink", "/withdraw.html", "withdrawals"]
        ];

        links.forEach(([id, path, feature]) => {

            const link = $(id);

            if (!link) return;

            link.setAttribute("href", path);

            link.addEventListener("click", event => {

                if (
                    !state.authenticated ||
                    state.loggingOut ||
                    state.sessionExpired
                ) {

                    event.preventDefault();

                    return;
                }

                if (
                    feature &&
                    (
                        state.refreshing ||
                        state.dashboard?.availability?.[feature] !== true
                    )
                ) {

                    event.preventDefault();

                    showToast(
                        "This service is temporarily unavailable.",
                        "warning"
                    );

                    return;
                }

                closeSidebar();
            });
        });
    }

    /* ==========================================
       27. NOTIFICATION RENDERING
       ========================================== */

    function renderNotifications() {

        const list = $("notificationList");

        if (!list) return;

        list.replaceChildren();

        const unreadCount = state.notifications.filter(

            notification => notification.read === false

        ).length;

        setText(
            "notificationCount",

            unreadCount > 99
                ? "99+"
                : unreadCount
        );

        setHidden(
            "notificationCount",
            unreadCount === 0
        );

        setDisabled(
            "markAllReadBtn",

            !state.notificationsAvailable ||
            unreadCount === 0 ||
            state.markingNotifications ||
            state.loggingOut ||
            state.refreshing
        );

        if (!state.notifications.length) {

            list.appendChild(

                createEmptyState(

                    "fa-regular fa-bell",

                    state.notificationsAvailable

                        ? "No notifications available."

                        : "In-app notification service unavailable."
                )
            );

            return;
        }

        state.notifications.slice(0, 50).forEach(
            notification => {

                const item = createElement(

                    "div",

                    notification.read === false
                        ? "notification-item unread"
                        : "notification-item"
                );

                const iconBox = createElement(
                    "div",
                    "notification-icon"
                );

                iconBox.appendChild(
                    createIcon("fa-regular fa-bell")
                );

                const content = createElement("div");

                content.append(

                    createElement(
                        "h4",
                        "",
                        notification.title || "Notification"
                    ),

                    createElement(
                        "p",
                        "",
                        notification.message || ""
                    ),

                    createElement(
                        "time",
                        "",
                        formatDateTime(notification.createdAt)
                    )
                );

                item.append(iconBox, content);

                list.appendChild(item);
            }
        );
    }

    /* ==========================================
       28. LOAD NOTIFICATIONS
       ========================================== */

    async function loadNotifications(generation) {

        try {

            const data = await requestJson(
                CONFIG.NOTIFICATIONS_URL
            );

            if (generation !== state.generation) {
                return;
            }

            if (
                data.success !== true ||
                data.notificationsAvailable === false ||
                !Array.isArray(data.notifications)
            ) {

                throw new ApiError(
                    "Notification service unavailable."
                );
            }

            state.notifications = data.notifications.filter(

                item =>
                    item &&
                    typeof item === "object"

            ).slice(0, 100);

            state.notificationsAvailable = true;

        } catch (error) {

            if (generation !== state.generation) {
                return;
            }

            if (error.status === 401) {
                throw error;
            }

            state.notifications = [];

            state.notificationsAvailable = false;
        }

        renderNotifications();
    }

    /* ==========================================
       29. MARK NOTIFICATIONS AS READ
       ========================================== */

    async function markAllNotificationsRead() {

        if (
            !state.authenticated ||
            !state.notificationsAvailable ||
            state.loggingOut ||
            state.refreshing ||
            state.markingNotifications
        ) return;

        state.markingNotifications = true;

        const generation = state.generation;

        setDisabled("markAllReadBtn", true);

        try {

            const data = await securePost(
                CONFIG.MARK_NOTIFICATIONS_URL
            );

            if (generation !== state.generation) {
                return;
            }

            if (data.success !== true) {

                throw new ApiError(
                    "Unable to update notifications."
                );
            }

            await loadNotifications(generation);

            if (generation !== state.generation) {
                return;
            }

            showToast(
                "Notifications marked as read.",
                "success"
            );

        } catch (error) {

            if (generation !== state.generation) {
                return;
            }

            if (error.status === 401) {

                handleSessionExpired();

            } else {

                showToast(
                    error.message,
                    "error"
                );
            }

        } finally {

            state.markingNotifications = false;

            if (generation === state.generation) {

                renderNotifications();
            }
        }
    }

    /* ==========================================
       30. SENSITIVE DATA CLEANUP
       ========================================== */

    function clearSensitiveData() {

        state.generation++;

        activeRequests.forEach(
            controller => controller.abort()
        );

        activeRequests.clear();

        state.user = null;

        state.dashboard = null;

        state.notifications = [];

        state.authenticated = false;

        state.notificationsAvailable = false;

        destroyCharts();

        closeSidebar();

        closeProfilePanel();

        closeNotificationPanel();

        renderFinancialSummary();

        renderDashboardDetails();

        renderNotifications();

        const privateFields = [
            "profileName",
            "profilePanelName",
            "profileEmail",
            "profileMobile",
            "maskedEmail",
            "maskedMobile",
            "lastLoginTime",
            "welcomeName",
            "profileRole",
            "mobileVerificationStatus",
            "emailVerificationStatus",
            "sidebarSecurityStatus"
        ];

        privateFields.forEach(id => {
            setText(id, "--");
        });

        setStatus(
            "mobileStatus",
            "--",
            "neutral"
        );

        setStatus(
            "emailStatus",
            "--",
            "neutral"
        );

        setStatus(
            "sessionStatus",
            "Inactive",
            "neutral"
        );

        setText("profileAvatar", "U");

        setText("profilePanelAvatar", "U");

        setHidden("adminNavigation", true);

        setHidden("adminDashboardLink", true);

        $("spendingLegend")?.replaceChildren();

        $("quickTransferForm")?.reset();

        $("toastContainer")?.replaceChildren();

        clearMessage();

        disableUnavailableFeatures();

        updateServiceAvailability();
    }

    /* ==========================================
       31. SESSION EXPIRY
       ========================================== */

    function handleSessionExpired() {

        if (state.sessionExpired) return;

        state.sessionExpired = true;

        setHidden("dashboardApp", true);

        setHidden("appLoader", true);

        clearSensitiveData();

        if ($("logoutDialog")?.open) {
            $("logoutDialog").close();
        }

        if ($("transferDialog")?.open) {
            $("transferDialog").close();
        }

        const dialog = $("sessionExpiredDialog");

        if (
            dialog &&
            typeof dialog.showModal === "function"
        ) {

            if (!dialog.open) {
                dialog.showModal();
            }

        } else {

            window.location.replace(
                CONFIG.LOGIN_URL
            );
        }
    }

    /* ==========================================
       32. LOGOUT CONFIRMATION
       ========================================== */

    function openLogoutDialog() {

        if (
            state.loggingOut ||
            state.sessionExpired
        ) return;

        closeProfilePanel();

        closeNotificationPanel();

        setText("logoutMessage", "");

        setHidden("logoutMessage", true);

        $("logoutMessage")?.classList.remove("error");

        const dialog = $("logoutDialog");

        if (
            dialog &&
            typeof dialog.showModal === "function"
        ) {

            if (!dialog.open) {
                dialog.showModal();
            }

        } else if (
            window.confirm("End your banking session?")
        ) {

            performLogout();
        }
    }

    function closeLogoutDialog() {

        if (state.loggingOut) return;

        if ($("logoutDialog")?.open) {

            $("logoutDialog").close();
        }

        refreshDashboard(false);
    }

    /* ==========================================
       33. SECURE LOGOUT
       ========================================== */

    async function performLogout() {

        if (
            state.loggingOut ||
            state.sessionExpired
        ) return;

        state.loggingOut = true;

        clearSensitiveData();

        setHidden("dashboardApp", true);

        const buttons = [
            "confirmLogoutBtn",
            "cancelLogoutBtn",
            "logoutBtn",
            "profileLogoutBtn"
        ];

        buttons.forEach(id => {
            setDisabled(id, true);
        });

        $("confirmLogoutBtn")?.classList.add(
            "loading"
        );

        setHidden("logoutMessage", false);

        setText(
            "logoutMessage",
            "Ending your banking session..."
        );

        let logoutConfirmed = false;

        try {

            const data = await securePost(
                CONFIG.LOGOUT_URL
            );

            if (data.success !== true) {

                throw new ApiError(
                    "Logout could not be confirmed."
                );
            }

            logoutConfirmed = true;

            window.location.replace(
                CONFIG.LOGIN_URL
            );

        } catch (error) {

            if (error.status === 401) {

                handleSessionExpired();

                return;
            }

            const message =

                error.status === 403

                    ? "Security token rejected. Please try again."

                    : "Logout could not be confirmed. Please try again.";

            setText(
                "logoutMessage",
                message
            );

            setHidden("logoutMessage", false);

            $("logoutMessage")?.classList.add(
                "error"
            );

            if (!$("logoutDialog")?.open) {

                showInitializationError(error);
            }

        } finally {

            state.loggingOut = false;

            $("confirmLogoutBtn")?.classList.remove(
                "loading"
            );

            if (
                !logoutConfirmed &&
                !state.sessionExpired
            ) {

                buttons.forEach(id => {
                    setDisabled(id, false);
                });
            }
        }
    }

    /* ==========================================
       34. APPLICATION LOADING STATE
       ========================================== */

    function showApplication() {

        setHidden("appLoader", true);

        setHidden("dashboardApp", false);
    }

    function showInitializationError(error) {

        const loader = $("appLoader");

        if (!loader) return;

        loader.replaceChildren();

        const logo = createElement(
            "div",
            "loader-logo",
            "N"
        );

        const title = createElement(
            "h2",
            "",
            "Dashboard Unavailable"
        );

        const description = createElement(

            "p",

            "",

            error.status === 403

                ? "Your account access could not be verified."

                : "Unable to load your authenticated dashboard."
        );

        const retry = createElement(
            "button",
            "primary-button",
            "Try Again"
        );

        retry.type = "button";

        retry.addEventListener("click", () => {
            window.location.reload();
        });

        const logout = createElement(
            "button",
            "secondary-button",
            "Secure Logout"
        );

        logout.type = "button";

        logout.addEventListener(
            "click",
            openLogoutDialog
        );

        loader.append(
            logo,
            title,
            description,
            retry,
            logout
        );

        setHidden("appLoader", false);

        setHidden("dashboardApp", true);
    }

    /* ==========================================
       35. LIVE DASHBOARD REFRESH
       ========================================== */

    async function refreshDashboard(manual = true) {

        if (
            state.refreshing ||
            state.loggingOut ||
            state.sessionExpired ||
            state.markingNotifications ||
            $("logoutDialog")?.open
        ) return;

        state.refreshing = true;

        const generation = ++state.generation;

        setDisabled("refreshDashboardBtn", true);

        setDisabled("analyticsPeriod", true);

        setDisabled("markAllReadBtn", true);

        updateServiceAvailability();

        $("refreshDashboardBtn")?.classList.add(
            "loading"
        );

        $("dashboardApp")?.setAttribute(
            "aria-busy",
            "true"
        );

        clearMessage();

        state.dashboard = null;

        renderFinancialSummary();

        renderDashboardDetails();

        try {

            const verified = await loadUserProfile(
                generation
            );

            if (
                !verified ||
                generation !== state.generation
            ) return;

            showApplication();

            await Promise.all([

                loadDashboardData(generation),

                loadNotifications(generation)
            ]);

            if (generation !== state.generation) {
                return;
            }

            renderFinancialSummary();

            renderDashboardDetails();

            renderAccountMessage();

            if (manual) {

                showToast(

                    state.dashboard

                        ? "Financial dashboard refreshed successfully."

                        : "Profile refreshed. Financial data unavailable.",

                    state.dashboard
                        ? "success"
                        : "warning"
                );
            }

        } catch (error) {

            if (generation !== state.generation) {
                return;
            }

            if (error.status === 401) {

                handleSessionExpired();

                return;
            }

            setHidden("dashboardApp", true);

            clearSensitiveData();

            showInitializationError(error);

        } finally {

            state.refreshing = false;

            $("refreshDashboardBtn")?.classList.remove(
                "loading"
            );

            setDisabled(
                "refreshDashboardBtn",
                state.loggingOut || state.sessionExpired
            );

            $("dashboardApp")?.setAttribute(
                "aria-busy",
                "false"
            );

            updateServiceAvailability();

            renderNotifications();
        }
    }

    /* ==========================================
       36. EVENT LISTENERS
       ========================================== */

    function registerEventListeners() {

        $("menuToggleBtn")?.addEventListener(
            "click",
            openSidebar
        );

        $("closeSidebarBtn")?.addEventListener(
            "click",
            () => closeSidebar(true)
        );

        $("sidebarOverlay")?.addEventListener(
            "click",
            () => closeSidebar(true)
        );

        $("profileBtn")?.addEventListener(
            "click",
            toggleProfilePanel
        );

        $("notificationBtn")?.addEventListener(
            "click",
            toggleNotificationPanel
        );

        $("toggleBalanceBtn")?.addEventListener(
            "click",
            toggleBalanceVisibility
        );

        $("refreshDashboardBtn")?.addEventListener(
            "click",
            () => refreshDashboard(true)
        );

        $("analyticsPeriod")?.addEventListener(
            "change",
            () => refreshDashboard(false)
        );

        $("markAllReadBtn")?.addEventListener(
            "click",
            markAllNotificationsRead
        );

        $("logoutBtn")?.addEventListener(
            "click",
            openLogoutDialog
        );

        $("profileLogoutBtn")?.addEventListener(
            "click",
            openLogoutDialog
        );

        $("cancelLogoutBtn")?.addEventListener(
            "click",
            closeLogoutDialog
        );

        $("confirmLogoutBtn")?.addEventListener(
            "click",
            performLogout
        );

        $("logoutDialog")?.addEventListener(

            "cancel",

            event => {

                event.preventDefault();

                if (!state.loggingOut) {
                    closeLogoutDialog();
                }
            }
        );

        $("sessionExpiredDialog")?.addEventListener(

            "cancel",

            event => {

                event.preventDefault();

                window.location.replace(
                    CONFIG.LOGIN_URL
                );
            }
        );

        $("quickTransferForm")?.addEventListener(

            "submit",

            event => {

                event.preventDefault();

                showToast(
                    "Transfer service is not available yet.",
                    "info"
                );
            }
        );

        document.addEventListener(

            "click",

            event => {

                if (
                    !(event.target instanceof Element)
                ) return;

                if (
                    !event.target.closest(".profile-wrapper")
                ) {

                    closeProfilePanel();
                }

                if (
                    !event.target.closest(".notification-wrapper")
                ) {

                    closeNotificationPanel();
                }
            }
        );

        document.addEventListener(

            "keydown",

            event => {

                if (event.key !== "Escape") {
                    return;
                }

                if (
                    $("logoutDialog")?.open ||
                    $("sessionExpiredDialog")?.open
                ) return;

                closeSidebar(true);

                if (
                    $("profilePanel") &&
                    !$("profilePanel").hidden
                ) {

                    closeProfilePanel();

                    $("profileBtn")?.focus();
                }

                if (
                    $("notificationPanel") &&
                    !$("notificationPanel").hidden
                ) {

                    closeNotificationPanel();

                    $("notificationBtn")?.focus();
                }
            }
        );

        window.addEventListener(

            "resize",

            () => {

                if (
                    window.innerWidth >
                    CONFIG.MOBILE_BREAKPOINT
                ) {

                    closeSidebar();
                }
            }
        );

        window.addEventListener(

            "online",

            () => {

                if (
                    !state.sessionExpired &&
                    !state.loggingOut
                ) {

                    refreshDashboard(false);
                }
            }
        );

        window.addEventListener(

            "offline",

            () => {

                showToast(
                    "Network connection unavailable.",
                    "warning"
                );
            }
        );

        document.addEventListener(

            "visibilitychange",

            () => {

                if (
                    document.visibilityState === "visible" &&
                    !state.sessionExpired &&
                    !state.loggingOut
                ) {

                    updateCurrentDate();

                    refreshDashboard(false);
                }
            }
        );

        window.addEventListener(

            "pagehide",

            () => {

                setHidden("dashboardApp", true);

                clearSensitiveData();
            }
        );

        window.addEventListener(

            "pageshow",

            event => {

                if (event.persisted) {

                    window.location.reload();
                }
            }
        );
    }

    /* ==========================================
       37. DASHBOARD INITIALIZATION
       ========================================== */

    async function initializeDashboard() {

        updateCurrentDate();

        disableUnavailableFeatures();

        configureBankingNavigation();

        updateServiceAvailability();

        setDisabled("markAllReadBtn", true);

        registerEventListeners();

        await refreshDashboard(false);
    }
    /* ==========================================
       38. MONEY TRANSFER DASHBOARD INTEGRATION
       NEXA BANK - VERSION 5.0
       ========================================== */

    const TRANSFER_TYPES = Object.freeze({
        DEPOSIT: {
            credit: true,
            label: "Deposit",
            description: "Deposit Money",
            icon: "fa-solid fa-arrow-down",
            css: "deposit"
        },

        WITHDRAWAL: {
            credit: false,
            label: "Withdrawal",
            description: "Withdrawal Money",
            icon: "fa-solid fa-arrow-up",
            css: "withdrawal"
        },

        TRANSFER_IN: {
            credit: true,
            label: "Money Received",
            description: "Incoming Transfer",
            icon: "fa-solid fa-arrow-down",
            css: "transfer-in"
        },

        TRANSFER_OUT: {
            credit: false,
            label: "Money Sent",
            description: "Outgoing Transfer",
            icon: "fa-solid fa-paper-plane",
            css: "transfer-out"
        }
    });

    /* ==========================================
       39. SIGNED MONEY UTILITIES
       ========================================== */

    function toSignedPaise(value) {

        if (
            typeof value !== "number" &&
            typeof value !== "string"
        ) {
            return null;
        }

        const text = String(value).trim();

        const negative = text.startsWith("-");

        const amount = toPaise(
            negative ? text.substring(1) : text
        );

        if (amount === null) {
            return null;
        }

        return negative ? -amount : amount;
    }

    function formatSignedPaise(value) {

        if (typeof value !== "bigint") {
            return "--";
        }

        if (value < 0n) {
            return "−" + formatPaise(-value);
        }

        return formatPaise(value);
    }

    /* ==========================================
       40. TRANSFER FINANCIAL VALIDATION
       ========================================== */

    function validateTransferTotals(
        deposits,
        withdrawals,
        transferIn,
        transferOut,
        credits,
        debits,
        netCashFlow
    ) {

        const values = [
            deposits,
            withdrawals,
            transferIn,
            transferOut,
            credits,
            debits
        ].map(toPaise);

        if (values.some(value => value === null)) {

            throw new ApiError(
                "Invalid transfer financial information."
            );
        }

        const [
            depositAmount,
            withdrawalAmount,
            incomingAmount,
            outgoingAmount,
            creditAmount,
            debitAmount
        ] = values;

        const net = toSignedPaise(netCashFlow);

        if (
            depositAmount + incomingAmount !== creditAmount ||
            withdrawalAmount + outgoingAmount !== debitAmount ||
            net === null ||
            creditAmount - debitAmount !== net
        ) {

            throw new ApiError(
                "Inconsistent financial totals."
            );
        }

        return {
            deposits: depositAmount,
            withdrawals: withdrawalAmount,
            transferIn: incomingAmount,
            transferOut: outgoingAmount,
            credits: creditAmount,
            debits: debitAmount,
            netCashFlow: net
        };
    }

    const originalValidateDashboard =
        validateDashboard;

    validateDashboard = function (data, period) {

        const dashboard =
            originalValidateDashboard(data, period);

        const summary = dashboard.summary;

        const monthly = validateTransferTotals(
            summary.monthlyDeposits,
            summary.monthlyWithdrawals,
            summary.monthlyTransferIn,
            summary.monthlyTransferOut,
            summary.monthlyCredits,
            summary.monthlyDebits,
            summary.monthlyNetCashFlow
        );

        if (
            monthly.deposits !== toPaise(summary.monthlyIncome) ||
            monthly.withdrawals !== toPaise(summary.monthlyExpenses)
        ) {

            throw new ApiError(
                "Invalid monthly financial summary."
            );
        }

        if (dashboard.availability.analytics === true) {

            const transferSummary =
                dashboard.transferSummary;

            if (
                !transferSummary ||
                transferSummary.currency !== "INR"
            ) {

                throw new ApiError(
                    "Transfer analytics unavailable."
                );
            }

            const totals = {
                deposits: 0n,
                withdrawals: 0n,
                transferIn: 0n,
                transferOut: 0n,
                credits: 0n,
                debits: 0n,
                netCashFlow: 0n
            };

            for (const point of dashboard.cashFlow) {

                const validated = validateTransferTotals(
                    point.deposits,
                    point.withdrawals,
                    point.transferIn,
                    point.transferOut,
                    point.credits,
                    point.debits,
                    point.netCashFlow
                );

                for (const key of Object.keys(totals)) {
                    totals[key] += validated[key];
                }
            }

            if (
                totals.transferIn !==
                    toPaise(transferSummary.totalTransferIn) ||

                totals.transferOut !==
                    toPaise(transferSummary.totalTransferOut) ||

                totals.credits !==
                    toPaise(transferSummary.totalCredits) ||

                totals.debits !==
                    toPaise(transferSummary.totalDebits) ||

                totals.netCashFlow !==
                    toSignedPaise(transferSummary.netCashFlow) ||

                totals.transferIn - totals.transferOut !==
                    toSignedPaise(transferSummary.netTransfers)
            ) {

                throw new ApiError(
                    "Inconsistent transfer analytics."
                );
            }
        }

        return dashboard;
    };

    /* ==========================================
       41. MONTHLY TRANSFER SUMMARY
       ========================================== */

    const originalRenderFinancialSummary =
        renderFinancialSummary;

    renderFinancialSummary = function () {

        originalRenderFinancialSummary();

        const summary =
            state.dashboard?.summary;

        const fields = [
            ["monthlyTransferIn", "monthlyTransferIn"],
            ["monthlyTransferOut", "monthlyTransferOut"],
            ["monthlyCredits", "monthlyCredits"],
            ["monthlyDebits", "monthlyDebits"],
            ["overviewTransferIn", "monthlyTransferIn"],
            ["overviewTransferOut", "monthlyTransferOut"]
        ];

        fields.forEach(([id, key]) => {

            setText(
                id,

                !state.balanceVisible
                    ? "₹ ••••••"
                    : formatCurrency(summary?.[key])
            );
        });

        const comparisons = [
            "transferInComparison",
            "transferOutComparison",
            "creditComparison",
            "debitComparison"
        ];

        comparisons.forEach(id => {

            setText(
                id,

                !state.balanceVisible
                    ? "Hidden"
                    : summary?.[id] ||
                        "No comparison available"
            );
        });

        const incoming = toPaise(
            summary?.monthlyTransferIn
        );

        const outgoing = toPaise(
            summary?.monthlyTransferOut
        );

        const netTransfers =
            incoming !== null && outgoing !== null
                ? incoming - outgoing
                : null;

        const netCashFlow = toSignedPaise(
            summary?.monthlyNetCashFlow
        );

        renderSignedFinancialValue(
            "overviewNetTransfers",
            netTransfers
        );

        renderSignedFinancialValue(
            "monthlyNetCashFlow",
            netCashFlow
        );
    };

    function renderSignedFinancialValue(id, amount) {

        const element = $(id);

        if (!element) return;

        element.classList.remove(
            "positive",
            "negative",
            "neutral"
        );

        if (!state.balanceVisible) {

            element.textContent = "₹ ••••••";

            element.classList.add("neutral");

            return;
        }

        element.textContent =
            formatSignedPaise(amount);

        element.classList.add(

            typeof amount !== "bigint"
                ? "neutral"

                : amount > 0n
                    ? "positive"

                    : amount < 0n
                        ? "negative"
                        : "neutral"
        );
    }

    /* ==========================================
       42. TRANSFER TRANSACTION VALIDATION
       ========================================== */

    function isValidDashboardTransaction(transaction) {

        if (
            !transaction ||
            !Object.hasOwn(
                TRANSFER_TYPES,
                transaction.type
            ) ||
            transaction.status !== "COMPLETED"
        ) {
            return false;
        }

        const amount = toPaise(transaction.amount);

        if (amount === null || amount <= 0n) {
            return false;
        }

        const type =
            TRANSFER_TYPES[transaction.type];

        return (
            transaction.credit === type.credit &&
            transaction.debit === !type.credit &&
            transaction.direction ===
                (type.credit ? "CREDIT" : "DEBIT") &&

            transaction.transfer ===
                ["TRANSFER_IN", "TRANSFER_OUT"]
                    .includes(transaction.type)
        );
    }

    /* ==========================================
       43. UPGRADED RECENT TRANSACTIONS
       ========================================== */

    renderTransactions = function (transactions = []) {

        const table = $("transactionTableBody");

        if (!table) return;

        table.replaceChildren();

        const available =
            state.dashboard?.availability?.transactions === true;

        const validTransactions =
            Array.isArray(transactions) &&
            transactions.every(isValidDashboardTransaction);

        if (
            !available ||
            !validTransactions ||
            transactions.length === 0
        ) {

            const row = createElement("tr");

            const cell = createElement("td");

            cell.colSpan = 4;

            cell.appendChild(

                createEmptyState(

                    "fa-solid fa-receipt",

                    !available
                        ? "Transaction history unavailable."

                        : !validTransactions
                            ? "Transaction information could not be validated."
                            : "No completed transactions available."
                )
            );

            row.appendChild(cell);

            table.appendChild(row);

            return;
        }

        transactions.slice(0, 10).forEach(transaction => {

            const type =
                TRANSFER_TYPES[transaction.type];

            const row = createElement("tr");

            const descriptionCell =
                createElement("td");

            const info = createElement(
                "div",
                "transaction-info"
            );

            const iconBox = createElement(
                "div",

                "transaction-icon " +
                (type.credit ? "green " : "red ") +
                type.css
            );

            iconBox.appendChild(
                createIcon(type.icon)
            );

            const details = createElement("div");

            const accountType =

                transaction.accountType === "SAVINGS"
                    ? "Savings Account"

                    : transaction.accountType === "CURRENT"
                        ? "Current Account"
                        : "Bank Account";

            const maskedAccount =

                typeof transaction.maskedAccountNumber === "string" &&
                /^XXXX XXXX \d{4}$/.test(
                    transaction.maskedAccountNumber
                )

                    ? transaction.maskedAccountNumber
                    : "";

            const category =

                type.label +
                " • " +
                accountType +

                (
                    maskedAccount
                        ? " • " + maskedAccount
                        : ""
                );

            details.append(

                createElement(
                    "span",
                    "transaction-name",
                    transaction.description ||
                        type.description
                ),

                createElement(
                    "span",
                    "transaction-category",
                    category
                )
            );

            info.append(iconBox, details);

            descriptionCell.appendChild(info);

            const dateCell = createElement(
                "td",
                "",
                formatDate(transaction.createdAt)
            );

            dateCell.title =
                formatDateTime(transaction.createdAt);

            const formattedAmount =

                !state.balanceVisible

                    ? "₹ ••••••"

                    : (type.credit ? "+" : "−") +
                        formatCurrency(transaction.amount);

            const amountCell = createElement(

                "td",

                type.credit
                    ? "amount-credit"
                    : "amount-debit",

                formattedAmount
            );

            const statusCell = createElement("td");

            statusCell.appendChild(

                createElement(
                    "span",
                    "status-success",
                    "Completed"
                )
            );

            row.append(
                descriptionCell,
                dateCell,
                amountCell,
                statusCell
            );

            table.appendChild(row);
        });
    };

    /* ==========================================
       44. CHART LABEL INTEGRATION
       ========================================== */

    function updateDashboardChartLabels() {

        const incomeDot = document.querySelector(
            ".chart-legend .income-dot"
        );

        const expenseDot = document.querySelector(
            ".chart-legend .expense-dot"
        );

        function updateLegend(dot, label) {

            if (!dot?.parentElement) return;

            const parent = dot.parentElement;

            if (
                parent.querySelectorAll(".legend-dot").length !== 1
            ) {
                return;
            }

            parent.replaceChildren(
                dot,
                document.createTextNode(" " + label)
            );
        }

        updateLegend(incomeDot, "Total Credits");

        updateLegend(expenseDot, "Total Debits");

        const sections = [

            [
                "cashFlowChart",
                "Deposits and incoming transfers versus withdrawals and outgoing transfers."
            ],

            [
                "transactionTableBody",
                "Your latest deposits, withdrawals and money transfers."
            ],

            [
                "spendingChart",
                "Deposits, withdrawals and transfers by transaction type."
            ]
        ];

        sections.forEach(([id, message]) => {

            const section = $(id)?.closest(
                ".dashboard-card"
            );

            const subtitle = section?.querySelector(
                ".section-header p"
            );

            if (subtitle) {
                subtitle.textContent = message;
            }
        });
    }

    /* ==========================================
       45. CASH FLOW CREDIT AND DEBIT CHART
       ========================================== */

    const originalRenderCashFlow =
        renderCashFlow;

    renderCashFlow = function (data = []) {

        const upgradedData =

            Array.isArray(data)

                ? data.map(item => ({

                    ...item,

                    income: item?.credits,

                    expenses: item?.debits
                }))

                : [];

        originalRenderCashFlow(upgradedData);

        const chart = state.cashFlowChart;

        if (chart) {

            chart.data.datasets[0].label =
                "Total Credits";

            chart.data.datasets[1].label =
                "Total Debits";

            chart.update("none");
        }

        updateDashboardChartLabels();
    };

    /* ==========================================
       46. TRANSACTION BREAKDOWN CHART
       ========================================== */

    const BREAKDOWN_COLORS = Object.freeze({

        "Deposits": "#8b5cf6",

        "Withdrawals": "#3b82f6",

        "Transfers In": "#22c55e",

        "Transfers Out": "#ef4444"
    });

    renderSpendingChart = function (data = []) {

        state.spendingChart?.destroy();

        state.spendingChart = null;

        $("spendingLegend")?.replaceChildren();

        setHidden("spendingChart", true);

        setHidden("spendingChartEmpty", false);

        if (!state.balanceVisible) {

            setChartMessage(
                "spendingChartEmpty",
                "Financial amounts are hidden."
            );

            return;
        }

        if (
            state.dashboard?.availability?.analytics !== true
        ) {

            setChartMessage(
                "spendingChartEmpty",
                "Transaction breakdown unavailable."
            );

            return;
        }

        const canvas = $("spendingChart");

        if (!chartAvailable() || !canvas) {

            setChartMessage(
                "spendingChartEmpty",
                "Chart library could not be loaded."
            );

            return;
        }

        if (!Array.isArray(data) || !data.length) {

            setChartMessage(
                "spendingChartEmpty",
                "No transactions in this period."
            );

            return;
        }

        const categories = new Set();

        const validData = data.filter(item => {

            if (
                !item ||
                !Object.hasOwn(
                    BREAKDOWN_COLORS,
                    item.category
                ) ||
                categories.has(item.category) ||
                chartNumber(item.amount) === null ||
                chartNumber(item.amount) <= 0
            ) {
                return false;
            }

            categories.add(item.category);

            return true;
        });

        if (
            validData.length !== data.length ||
            !validData.length
        ) {

            setChartMessage(
                "spendingChartEmpty",
                "Invalid transaction breakdown."
            );

            return;
        }

        const total = validData.reduce(

            (sum, item) =>
                sum + toPaise(item.amount),

            0n
        );

        setHidden("spendingChartEmpty", true);

        setHidden("spendingChart", false);

        try {

            state.spendingChart = new window.Chart(

                canvas,

                {
                    type: "doughnut",

                    data: {

                        labels: validData.map(
                            item => item.category
                        ),

                        datasets: [
                            {
                                data: validData.map(
                                    item => chartNumber(item.amount)
                                ),

                                backgroundColor: validData.map(
                                    item => BREAKDOWN_COLORS[item.category]
                                ),

                                borderColor: "#141d30",

                                borderWidth: 3,

                                hoverOffset: 5
                            }
                        ]
                    },

                    options: {

                        responsive: true,

                        maintainAspectRatio: false,

                        cutout: "72%",

                        animation: chartAnimation(),

                        plugins: {

                            legend: {
                                display: false
                            },

                            tooltip: {

                                callbacks: {

                                    label(context) {

                                        const item =
                                            validData[context.dataIndex];

                                        return item.category +
                                            ": " +
                                            formatCurrency(item.amount);
                                    }
                                }
                            }
                        }
                    }
                }
            );

            validData.forEach(item => {

                const amount = toPaise(item.amount);

                const percentage =

                    total > 0n

                        ? Number(
                            (amount * 10000n + total / 2n) /
                            total
                        ) / 100

                        : 0;

                const row = createElement(
                    "div",
                    "spending-legend-item"
                );

                row.append(

                    createElement(
                        "span",
                        "",
                        `${item.category} (${percentage.toFixed(2)}%)`
                    ),

                    createElement(
                        "strong",
                        "",
                        formatCurrency(item.amount)
                    )
                );

                $("spendingLegend")?.appendChild(row);
            });

        } catch {

            window.Chart.getChart?.(canvas)?.destroy();

            state.spendingChart = null;

            setHidden("spendingChart", true);

            setHidden("spendingChartEmpty", false);

            $("spendingLegend")?.replaceChildren();

            setChartMessage(
                "spendingChartEmpty",
                "Unable to display transaction breakdown."
            );
        }
    };

    /* ==========================================
       47. TRANSFER FEATURE SECURITY
       ========================================== */

    const originalDisableUnavailableFeatures =
        disableUnavailableFeatures;

    disableUnavailableFeatures = function () {

        originalDisableUnavailableFeatures();

        setDisabled("welcomeTransferBtn", true);

        setDisabled("quickTransferBtn", true);

        setDisabled("transferFields", true);

        setDisabled("transferSubmitBtn", true);

        setDisabled("confirmTransferBtn", true);

        setText(
            "transferAvailability",

            "Money transfer execution will be available " +
            "after secure receiver verification and " +
            "email OTP integration."
        );
    };

    /* ==========================================
       END OF MONEY TRANSFER DASHBOARD INTEGRATION
       ========================================== */
       /* ==========================================
       48. SECURE MONEY TRANSFER NAVIGATION
       ========================================== */

    const transferNavigationButtons = [
        "transferNavBtn",
        "welcomeTransferBtn",
        "quickTransferBtn"
    ];

    function canOpenMoneyTransfer() {

        return state.authenticated &&
            !state.loggingOut &&
            !state.sessionExpired &&
            !state.refreshing &&
            state.dashboard !== null &&
            state.user?.emailVerified === true &&
            state.user?.accountStatus === "ACTIVE" &&
            state.user?.termsAccepted === true;
    }

    const originalUpdateServiceAvailability =
        updateServiceAvailability;

    updateServiceAvailability = function () {

        originalUpdateServiceAvailability();

        const enabled = canOpenMoneyTransfer();

        transferNavigationButtons.forEach(id => {
            setDisabled(id, !enabled);
        });

        setHidden("welcomeTransferBtn", !enabled);

        // Keep the legacy transfer form disabled.
        setDisabled("transferFields", true);
        setDisabled("transferSubmitBtn", true);
        setDisabled("confirmTransferBtn", true);

        setText(
            "transferAvailability",
            enabled
                ? "Use Send Money to open the secure transfer page."
                : "Money transfer is temporarily unavailable."
        );
    };

    transferNavigationButtons.forEach(id => {

        const button = $(id);

        if (!button) return;

        button.addEventListener("click", () => {

            if (!canOpenMoneyTransfer()) {

                showToast(
                    "Money transfer is currently unavailable.",
                    "warning"
                );

                return;
            }

            closeSidebar();

            window.location.assign("/transfer.html");

        });

    });

    /* ==========================================
       END OF SECURE MONEY TRANSFER NAVIGATION
       ========================================== */

    // ==========================================
    // NEXA SECURE MY PROFILE NAVIGATION
    // ==========================================

    const myProfileButton = document.querySelector(
        'button[data-feature="profile"]'
    );

    function canOpenMyProfile() {

        return (

            state.authenticated === true &&

            state.user?.emailVerified === true &&

            state.user?.accountStatus === "ACTIVE" &&

            state.user?.termsAccepted === true &&

            !state.loggingOut &&

            !state.sessionExpired

        );

    }

    function synchronizeMyProfileButton() {

        if (!myProfileButton) return;

        const disabled = !canOpenMyProfile();

        if (myProfileButton.disabled !== disabled) {

            myProfileButton.disabled = disabled;

        }

    }

    if (myProfileButton) {

        myProfileButton.addEventListener("click", () => {

            if (!canOpenMyProfile()) {

                showToast(
                    "My Profile is currently unavailable.",
                    "warning"
                );

                return;

            }

            closeSidebar();

            window.location.assign("/profile.html");

        });

        window.setInterval(
            synchronizeMyProfileButton,
            500
        );

    }

    // ==========================================
    // END OF SECURE MY PROFILE NAVIGATION
    // ==========================================

    initializeDashboard();

});

/* ==========================================
   END OF NEXA BANK SECURE BANKING DASHBOARD
   ========================================== */
/* ==========================================
   NEXA BANK - TRANSACTION NAVIGATION
   Phase 25.12.2
   ========================================== */

document.addEventListener("DOMContentLoaded", () => {

    const transactionLinks = [
        "transactionsNavLink",
        "welcomeTransactionsLink",
        "quickStatementLink",
        "viewTransactionsLink"
    ];

    transactionLinks.forEach(id => {

        const link = document.getElementById(id);

        if (!link) return;

        link.setAttribute("href", "/transactions.html");
        link.removeAttribute("aria-disabled");
        link.removeAttribute("tabindex");

        link.addEventListener("click", async event => {

            event.preventDefault();

            try {

                const response = await fetch("/api/user/me", {
                    method: "GET",
                    credentials: "same-origin",
                    cache: "no-store",
                    redirect: "error",
                    headers: {
                        Accept: "application/json"
                    }
                });

                if (response.status === 401 ||
                    response.status === 403) {

                    window.location.replace("/login.html");
                    return;
                }

                if (!response.ok) {
                    throw new Error("Service unavailable");
                }

                const data = await response.json();

                if (
                    data.success === true &&
                    data.authenticated === true &&
                    data.user?.emailVerified === true &&
                    data.user?.termsAccepted === true &&
                    data.user?.accountStatus === "ACTIVE" &&
                    ["USER", "ADMIN"].includes(data.user?.role)
                ) {

                    window.location.assign("/transactions.html");

                } else {

                    window.location.replace("/login.html");

                }

            } catch (error) {

                console.error("Transaction navigation unavailable.");

                alert(
                    "Unable to open transactions. Please try again."
                );

            }

        });

    });

});


// NEXA QUICK TRANSFER INTEGRATION

document.addEventListener("DOMContentLoaded", function () {

    const form = document.getElementById("quickTransferForm");

    if (!form) {
        return;
    }

    const link = document.createElement("a");

    link.href = "/transfer.html";

    link.className = "primary-button";

    link.textContent = "Quick Transfer";

    link.style.display = "flex";

    link.style.justifyContent = "center";

    link.style.alignItems = "center";

    link.style.textDecoration = "none";

    link.style.padding = "14px";

    const info = document.createElement("p");

    info.textContent =
        "Send money securely using Email OTP verification.";

    info.style.marginBottom = "16px";

    form.hidden = true;

    form.style.display = "none";

    form.after(info, link);

});
