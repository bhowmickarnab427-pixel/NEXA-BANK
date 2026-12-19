
"use strict";

/* NEXA BANK - SECURE BANKING DASHBOARD */

document.addEventListener("DOMContentLoaded", () => {

    const CONFIG = Object.freeze({
        LOGIN_URL: "/login.html",
        PROFILE_URL: "/api/user/me",
        DASHBOARD_URL: "/api/user/dashboard",
        ACCOUNTS_URL: "/api/accounts",
        ACCOUNT_SUMMARY_URL: "/api/accounts/summary",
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
        accountSummary: null,
        savingsBalance: null,
        accountsAvailable: false,
        dashboardAvailable: false,
        notificationsAvailable: false,
        notifications: [],
        authenticated: false,
        balanceVisible: true,
        refreshing: false,
        loggingOut: false,
        sessionExpired: false,
        markingNotifications: false,
        generation: 0,
        cashFlowChart: null,
        spendingChart: null
    };

    const activeRequests = new Set();

    /* ==========================================
       1. API ERROR CLASS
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
       3. CURRENCY FORMATTING
       ========================================== */

    const currencyFormatter = new Intl.NumberFormat(
        "en-IN",
        {
            style: "currency",
            currency: "INR",
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        }
    );

    function toNumber(value) {

        if (
            typeof value !== "number" &&
            typeof value !== "string"
        ) {
            return null;
        }

        if (
            typeof value === "string" &&
            !value.trim()
        ) {
            return null;
        }

        const number = Number(value);

        return Number.isFinite(number)
            ? number
            : null;
    }

    function toPaise(value) {

        if (
            typeof value !== "number" &&
            typeof value !== "string"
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

        const paise = whole * 100n + fraction;

        if (
            typeof value === "number" &&
            paise > BigInt(Number.MAX_SAFE_INTEGER)
        ) {
            return null;
        }

        return paise;
    }

    function formatPaise(paise) {

        if (typeof paise !== "bigint") {
            return "--";
        }

        const rupees = paise / 100n;

        const fraction = String(
            paise % 100n
        ).padStart(2, "0");

        const formatted = new Intl.NumberFormat(
            "en-IN"
        ).format(rupees);

        return `₹${formatted}.${fraction}`;
    }

    function formatCurrency(value) {

        const number = toNumber(value);

        return number === null
            ? "--"
            : currencyFormatter.format(number);
    }

    /* ==========================================
       4. DATE FORMATTING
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

        const csrf = await loadCsrfToken();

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
       12. RENDER AUTHENTICATED USER
       ========================================== */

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

            user.emailVerified === true
                ? "Email address verified"
                : "Email address not verified"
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

        // Admin dashboard is not implemented yet.

        setHidden("adminDashboardLink", true);
    }

    /* ==========================================
       13. SESSION VALIDATION
       ========================================== */

    async function loadUserProfile(generation) {

        const data = await requestJson(
            CONFIG.PROFILE_URL
        );

        if (generation !== state.generation) {
            return false;
        }

        const user = data.user || data;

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
       14. BANK ACCOUNT SUMMARY API
       ========================================== */

    async function loadAccountSummary(generation) {

        state.accountSummary = null;

        state.accountsAvailable = false;

        try {

            const data = await requestJson(
                CONFIG.ACCOUNT_SUMMARY_URL
            );

            if (generation !== state.generation) {
                return;
            }

            const totalBalance = toPaise(
                data.totalBalance
            );

            if (
                data.success !== true ||
                data.currency !== "INR" ||
                totalBalance === null ||
                !Number.isSafeInteger(data.totalAccounts) ||
                data.totalAccounts < 0
            ) {

                throw new ApiError(
                    "Invalid bank account summary."
                );
            }

            state.accountSummary = {

                totalBalance,

                totalAccounts: data.totalAccounts
            };

            state.accountsAvailable = true;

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

            state.accountSummary = null;

            state.accountsAvailable = false;
        }
    }

    /* ==========================================
       15. SAVINGS ACCOUNT BALANCE
       ========================================== */

    async function loadSavingsBalance(generation) {

        state.savingsBalance = null;

        try {

            const data = await requestJson(
                CONFIG.ACCOUNTS_URL
            );

            if (generation !== state.generation) {
                return;
            }

            if (
                data.success !== true ||
                !Array.isArray(data.accounts)
            ) {

                throw new ApiError(
                    "Invalid bank account response."
                );
            }

            let savingsBalance = 0n;

            for (const account of data.accounts) {

                if (
                    !account ||
                    !["SAVINGS", "CURRENT"].includes(
                        account.accountType
                    ) ||
                    !["ACTIVE", "FROZEN", "CLOSED"].includes(
                        account.accountStatus
                    ) ||
                    account.currency !== "INR"
                ) {

                    throw new ApiError(
                        "Invalid bank account details."
                    );
                }

                if (
                    account.accountType !== "SAVINGS" ||
                    account.accountStatus === "CLOSED"
                ) {
                    continue;
                }

                const balance = toPaise(
                    account.balance
                );

                if (balance === null) {

                    throw new ApiError(
                        "Invalid savings account balance."
                    );
                }

                savingsBalance += balance;
            }

            state.savingsBalance = savingsBalance;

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

            state.savingsBalance = null;
        }
    }

    /* ==========================================
       16. FINANCIAL SUMMARY
       ========================================== */

    function renderFinancialSummary() {

        const summary =
            state.dashboard?.summary || {};

        const totalBalance =
            state.accountSummary?.totalBalance ?? null;

        const savingsBalance =
            state.savingsBalance;

        const values = [

            [
                "totalBalance",
                formatPaise(totalBalance)
            ],

            [
                "monthlyIncome",
                formatCurrency(summary.monthlyIncome)
            ],

            [
                "monthlyExpenses",
                formatCurrency(summary.monthlyExpenses)
            ],

            [
                "totalSavings",
                formatPaise(savingsBalance)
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

            state.balanceVisible
                ? summary.incomeComparison ||
                    "No data available"
                : "Hidden"
        );

        setText(
            "expenseComparison",

            state.balanceVisible
                ? summary.expenseComparison ||
                    "No data available"
                : "Hidden"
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
       20. RECENT TRANSACTIONS
       ========================================== */

    function renderTransactions(transactions = []) {

        const table = $("transactionTableBody");

        if (!table) return;

        table.replaceChildren();

        if (
            !Array.isArray(transactions) ||
            transactions.length === 0
        ) {

            const row = createElement("tr");

            const cell = createElement("td");

            cell.colSpan = 4;

            cell.appendChild(
                createEmptyState(
                    "fa-solid fa-receipt",
                    "No transactions available."
                )
            );

            row.appendChild(cell);

            table.appendChild(row);

            return;
        }

        transactions.slice(0, 10).forEach(transaction => {

            if (
                !transaction ||
                typeof transaction !== "object"
            ) return;

            const row = createElement("tr");

            const descriptionCell = createElement("td");

            const info = createElement(
                "div",
                "transaction-info"
            );

            const credit =
                transaction.type === "CREDIT";

            const debit =
                transaction.type === "DEBIT";

            const iconBox = createElement(
                "div",

                "transaction-icon " +
                (credit ? "green" : debit ? "red" : "blue")
            );

            iconBox.appendChild(
                createIcon(

                    credit
                        ? "fa-solid fa-arrow-down"
                        : debit
                            ? "fa-solid fa-arrow-up"
                            : "fa-solid fa-receipt"
                )
            );

            const details = createElement("div");

            details.append(

                createElement(
                    "span",
                    "transaction-name",
                    transaction.description || "Transaction"
                ),

                createElement(
                    "span",
                    "transaction-category",
                    transaction.category || "Uncategorized"
                )
            );

            info.append(iconBox, details);

            descriptionCell.appendChild(info);

            const dateCell = createElement(
                "td",
                "",
                formatDate(transaction.createdAt)
            );

            const amount = toNumber(
                transaction.amount
            );

            const formattedAmount =

                !state.balanceVisible
                    ? "₹ ••••••"

                    : amount === null
                        ? "--"

                        : (credit ? "+" : debit ? "−" : "") +
                            formatCurrency(Math.abs(amount));

            const amountCell = createElement(

                "td",

                credit
                    ? "amount-credit"
                    : debit
                        ? "amount-debit"
                        : "",

                formattedAmount
            );

            const statusCell = createElement("td");

            const statuses = {

                COMPLETED: ["Completed", "success"],

                PENDING: ["Pending", "warning"],

                FAILED: ["Failed", "danger"],

                CANCELLED: ["Cancelled", "neutral"]
            };

            const status = Object.hasOwn(
                statuses,
                transaction.status
            )

                ? statuses[transaction.status]
                : ["Unavailable", "neutral"];

            const statusBadge = createElement(
                "span",
                `status-${status[1]}`,
                status[0]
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

    const chartColors = [

        "#8b5cf6",
        "#3b82f6",
        "#22c55e",
        "#f59e0b",
        "#ef4444",
        "#06b6d4",
        "#ec4899",
        "#64748b"
    ];

    /* ==========================================
       22. CASH FLOW ANALYTICS
       ========================================== */

    function renderCashFlow(data = []) {

        state.cashFlowChart?.destroy();

        state.cashFlowChart = null;

        setHidden("cashFlowChart", true);

        setHidden("cashFlowEmpty", false);

        const canvas = $("cashFlowChart");

        if (
            !state.balanceVisible ||
            !chartAvailable() ||
            !canvas ||
            !Array.isArray(data)
        ) return;

        const validData = data.filter(item =>

            item &&
            typeof item.label === "string" &&
            toNumber(item.income) !== null &&
            toNumber(item.expenses) !== null &&
            Number(item.income) >= 0 &&
            Number(item.expenses) >= 0

        ).slice(0, 366);

        if (!validData.length) return;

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
                                label: "Income",

                                data: validData.map(
                                    item => Number(item.income)
                                ),

                                backgroundColor: "#8b5cf6",

                                borderRadius: 5,

                                maxBarThickness: 32
                            },

                            {
                                label: "Expenses",

                                data: validData.map(
                                    item => Number(item.expenses)
                                ),

                                backgroundColor: "#3b82f6",

                                borderRadius: 5,

                                maxBarThickness: 32
                            }
                        ]
                    },

                    options: {

                        responsive: true,

                        maintainAspectRatio: false,

                        animation: chartAnimation(),

                        plugins: {

                            legend: {
                                display: false
                            },

                            tooltip: {

                                callbacks: {

                                    label(context) {

                                        return context.dataset.label +
                                            ": " +
                                            formatCurrency(
                                                context.parsed.y
                                            );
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
                                    color: "#94a3b8",
                                    maxTicksLimit: 8
                                }
                            },

                            y: {

                                beginAtZero: true,

                                grid: {
                                    color: "rgba(148,163,184,0.12)"
                                },

                                ticks: {
                                    color: "#94a3b8"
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
        }
    }

    /* ==========================================
       23. SPENDING BREAKDOWN
       ========================================== */

    function renderSpendingChart(data = []) {

        state.spendingChart?.destroy();

        state.spendingChart = null;

        $("spendingLegend")?.replaceChildren();

        setHidden("spendingChart", true);

        setHidden("spendingChartEmpty", false);

        const canvas = $("spendingChart");

        if (
            !state.balanceVisible ||
            !chartAvailable() ||
            !canvas ||
            !Array.isArray(data)
        ) return;

        const validData = data.filter(item =>

            item &&
            typeof item.category === "string" &&
            toNumber(item.amount) !== null &&
            Number(item.amount) > 0

        ).slice(0, 30);

        if (!validData.length) return;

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
                                    item => Number(item.amount)
                                ),

                                backgroundColor: validData.map(
                                    (_, index) =>
                                        chartColors[
                                            index % chartColors.length
                                        ]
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

                                        return context.label +
                                            ": " +
                                            formatCurrency(
                                                context.parsed
                                            );
                                    }
                                }
                            }
                        }
                    }
                }
            );

            validData.forEach(item => {

                const row = createElement(
                    "div",
                    "spending-legend-item"
                );

                row.append(

                    createElement(
                        "span",
                        "",
                        item.category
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
        }
    }

    /* ==========================================
       24. DASHBOARD DETAILS
       ========================================== */

    function renderDashboardDetails() {

        const data = state.dashboard || {};

        renderDebitCard(data.debitCard || null);

        renderTransactions(
            data.recentTransactions || []
        );

        renderCashFlow(
            data.cashFlow || []
        );

        renderSpendingChart(
            data.spendingBreakdown || []
        );
    }

    /* ==========================================
       25. EXISTING DASHBOARD API
       ========================================== */

    async function loadDashboardData(generation) {

        try {

            const period =
                $("analyticsPeriod")?.value || "30d";

            const allowedPeriods = [
                "7d",
                "30d",
                "90d",
                "1y"
            ];

            const safePeriod =
                allowedPeriods.includes(period)
                    ? period
                    : "30d";

            const data = await requestJson(

                CONFIG.DASHBOARD_URL +
                "?period=" +
                encodeURIComponent(safePeriod)
            );

            if (generation !== state.generation) {
                return;
            }

            if (
                data.success !== true ||
                data.bankingAvailable === false
            ) {

                throw new ApiError(
                    "Financial analytics unavailable."
                );
            }

            state.dashboard = data.dashboard || data;

            state.dashboardAvailable = true;

            setDisabled(
                "analyticsPeriod",
                false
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

            state.dashboardAvailable = false;

            setDisabled(
                "analyticsPeriod",
                true
            );
        }
    }

    /* ==========================================
       26. ACCOUNT AVAILABILITY MESSAGE
       ========================================== */

    function renderAccountMessage() {

        if (!state.accountsAvailable) {

            showMessage(
                "Account balance is temporarily unavailable. " +
                "Please refresh or visit My Accounts.",
                "warning"
            );

            return;
        }

        const total =
            state.accountSummary.totalAccounts;

        if (total === 0) {

            showMessage(
                "You do not have a bank account yet. " +
                "Visit My Accounts to create your first account.",
                "info"
            );

            return;
        }

        if (state.savingsBalance === null) {

            showMessage(
                "Total balance is available, but savings balance " +
                "could not be loaded. Please refresh.",
                "warning"
            );

            return;
        }

        if (!state.dashboardAvailable) {

            showMessage(
                "Bank account management is available. " +
                "Deposit, withdrawal, transfer and analytics " +
                "services are not available yet.",
                "info"
            );

            return;
        }

        clearMessage();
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
            state.markingNotifications
        );

        if (!state.notifications.length) {

            list.appendChild(
                createEmptyState(

                    "fa-regular fa-bell",

                    state.notificationsAvailable
                        ? "No notifications available."
                        : "Notification service unavailable."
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
                        formatDateTime(
                            notification.createdAt
                        )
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

            state.notifications =

                data.notifications.filter(
                    item =>
                        item &&
                        typeof item === "object"
                ).slice(0, 100);

            state.notificationsAvailable = true;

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
       30. DISABLE UNIMPLEMENTED FEATURES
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

            "Transfer service is not available yet. " +
            "Transaction backend integration is pending."
        );
    }

    /* ==========================================
       31. ACCOUNT NAVIGATION
       ========================================== */

    function configureAccountNavigation() {

        const links = [

            $("myAccountsLink"),

            $("welcomeAccountsLink")
        ];

        links.forEach(link => {

            if (!link) return;

            link.setAttribute(
                "href",
                "/accounts.html"
            );

            link.removeAttribute("disabled");

            link.removeAttribute("aria-disabled");

            link.addEventListener("click", event => {

                if (
                    !state.authenticated ||
                    state.loggingOut ||
                    state.sessionExpired
                ) {

                    event.preventDefault();

                    return;
                }

                closeSidebar();
            });
        });
    }

    /* ==========================================
       32. SENSITIVE DATA CLEANUP
       ========================================== */

    function clearSensitiveData() {

        state.generation++;

        activeRequests.forEach(
            controller => controller.abort()
        );

        activeRequests.clear();

        state.user = null;

        state.dashboard = null;

        state.accountSummary = null;

        state.savingsBalance = null;

        state.notifications = [];

        state.authenticated = false;

        state.accountsAvailable = false;

        state.dashboardAvailable = false;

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
    }

    /* ==========================================
       33. SESSION EXPIRY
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
       34. LOGOUT CONFIRMATION
       ========================================== */

    function openLogoutDialog() {

        if (
            state.loggingOut ||
            state.sessionExpired
        ) return;

        closeProfilePanel();

        closeNotificationPanel();

        setText("logoutMessage", "");

        $("logoutMessage")?.classList.remove(
            "error"
        );

        const dialog = $("logoutDialog");

        if (
            dialog &&
            typeof dialog.showModal === "function"
        ) {

            if (!dialog.open) {

                dialog.showModal();
            }

        } else if (
            window.confirm(
                "End your banking session?"
            )
        ) {

            performLogout();
        }
    }

    function closeLogoutDialog() {

        if (state.loggingOut) return;

        if ($("logoutDialog")?.open) {

            $("logoutDialog").close();
        }
    }

    /* ==========================================
       35. SECURE LOGOUT
       ========================================== */

    async function performLogout() {

        if (
            state.loggingOut ||
            state.sessionExpired
        ) return;

        state.loggingOut = true;

        state.generation++;

        activeRequests.forEach(
            controller => controller.abort()
        );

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

        setText(
            "logoutMessage",
            "Ending your banking session..."
        );

        try {

            const data = await securePost(
                CONFIG.LOGOUT_URL
            );

            if (data.success !== true) {

                throw new ApiError(
                    "Logout could not be confirmed."
                );
            }

            setHidden("dashboardApp", true);

            clearSensitiveData();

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

            $("logoutMessage")?.classList.add(
                "error"
            );

            showToast(
                message,
                "error"
            );

        } finally {

            state.loggingOut = false;

            $("confirmLogoutBtn")?.classList.remove(
                "loading"
            );

            buttons.forEach(id => {

                setDisabled(id, false);
            });
        }
    }

    /* ==========================================
       36. APPLICATION LOADING STATE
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

                : "Unable to verify your authenticated session."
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
       37. DASHBOARD REFRESH
       ========================================== */

    async function refreshDashboard(manual = true) {

        if (
            state.refreshing ||
            state.loggingOut ||
            state.sessionExpired
        ) return;

        state.refreshing = true;

        const generation = ++state.generation;

        setDisabled(
            "refreshDashboardBtn",
            true
        );

        $("refreshDashboardBtn")?.classList.add(
            "loading"
        );

        $("dashboardApp")?.setAttribute(
            "aria-busy",
            "true"
        );

        clearMessage();

        try {

            const verified = await loadUserProfile(
                generation
            );

            if (
                !verified ||
                generation !== state.generation
            ) return;

            state.accountSummary = null;

            state.savingsBalance = null;

            state.dashboard = null;

            renderFinancialSummary();

            renderDashboardDetails();

            showApplication();

            /*
             * Bank account management works independently
             * from transaction analytics and notifications.
             */

            await Promise.all([

                loadAccountSummary(generation),

                loadSavingsBalance(generation),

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

                const complete =
                    state.accountsAvailable &&
                    state.savingsBalance !== null;

                showToast(

                    complete

                        ? "Account balances refreshed."

                        : "Profile refreshed. Some account data is unavailable.",

                    complete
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
                false
            );

            $("dashboardApp")?.setAttribute(
                "aria-busy",
                "false"
            );
        }
    }

    /* ==========================================
       38. EVENT LISTENERS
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

                if (state.loggingOut) {

                    event.preventDefault();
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
                    !event.target.closest(
                        ".profile-wrapper"
                    )
                ) {

                    closeProfilePanel();
                }

                if (
                    !event.target.closest(
                        ".notification-wrapper"
                    )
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

                setHidden(
                    "dashboardApp",
                    true
                );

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
       39. DASHBOARD INITIALIZATION
       ========================================== */

    async function initializeDashboard() {

        updateCurrentDate();

        disableUnavailableFeatures();

        configureAccountNavigation();

        setDisabled(
            "analyticsPeriod",
            true
        );

        setDisabled(
            "markAllReadBtn",
            true
        );

        registerEventListeners();

        await refreshDashboard(false);
    }

    initializeDashboard();

});

/* ==========================================
   END OF NEXA BANK SECURE BANKING DASHBOARD
   ========================================== */
