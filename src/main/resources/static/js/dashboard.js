
/* ==========================================
   NEXA BANK - DASHBOARD CONTROLLER
   Version: 1.0
   ========================================== */

"use strict";

document.addEventListener("DOMContentLoaded", () => {

    /* ==========================================
       1. APPLICATION CONFIGURATION
       ========================================== */

    const CONFIG = Object.freeze({

        LOGIN_URL: "/login.html",

        CSRF_URL: "/api/auth/csrf",

        LOGOUT_URL: "/api/auth/logout",

        PROFILE_URL: "/api/user/me",

        DASHBOARD_URL: "/api/user/dashboard",

        NOTIFICATIONS_URL: "/api/user/notifications",

        MARK_NOTIFICATIONS_URL:
            "/api/user/notifications/read-all",

        REQUEST_TIMEOUT: 15000,

        TOAST_DURATION: 4500,

        MOBILE_BREAKPOINT: 992

    });

    /* ==========================================
       2. DOM REFERENCES
       ========================================== */

    const $ = id => document.getElementById(id);

    const elements = {

        appLoader: $("appLoader"),
        dashboardApp: $("dashboardApp"),
        dashboardMessage: $("dashboardMessage"),

        sidebar: $("sidebar"),
        sidebarOverlay: $("sidebarOverlay"),
        menuToggleBtn: $("menuToggleBtn"),
        closeSidebarBtn: $("closeSidebarBtn"),

        currentDate: $("currentDate"),
        refreshDashboardBtn: $("refreshDashboardBtn"),

        welcomeName: $("welcomeName"),

        profileBtn: $("profileBtn"),
        profilePanel: $("profilePanel"),
        profileName: $("profileName"),
        profileRole: $("profileRole"),
        profileAvatar: $("profileAvatar"),
        profilePanelAvatar: $("profilePanelAvatar"),
        profilePanelName: $("profilePanelName"),
        profileEmail: $("profileEmail"),
        profileMobile: $("profileMobile"),

        mobileVerificationStatus:
            $("mobileVerificationStatus"),

        emailVerificationStatus:
            $("emailVerificationStatus"),

        adminNavigation: $("adminNavigation"),
        adminDashboardLink: $("adminDashboardLink"),

        notificationBtn: $("notificationBtn"),
        notificationPanel: $("notificationPanel"),
        notificationCount: $("notificationCount"),
        notificationList: $("notificationList"),
        markAllReadBtn: $("markAllReadBtn"),

        totalBalance: $("totalBalance"),
        monthlyIncome: $("monthlyIncome"),
        monthlyExpenses: $("monthlyExpenses"),
        totalSavings: $("totalSavings"),

        incomeComparison: $("incomeComparison"),
        expenseComparison: $("expenseComparison"),

        toggleBalanceBtn: $("toggleBalanceBtn"),
        balanceVisibilityIcon: $("balanceVisibilityIcon"),

        cashFlowChart: $("cashFlowChart"),
        cashFlowEmpty: $("cashFlowEmpty"),

        spendingChart: $("spendingChart"),
        spendingChartEmpty: $("spendingChartEmpty"),
        spendingLegend: $("spendingLegend"),

        analyticsPeriod: $("analyticsPeriod"),

        debitCardNumber: $("debitCardNumber"),
        cardHolderName: $("cardHolderName"),
        cardExpiry: $("cardExpiry"),
        cardStatus: $("cardStatus"),

        transactionTableBody: $("transactionTableBody"),

        maskedMobile: $("maskedMobile"),
        maskedEmail: $("maskedEmail"),
        mobileStatus: $("mobileStatus"),
        emailStatus: $("emailStatus"),
        sessionStatus: $("sessionStatus"),
        lastLoginTime: $("lastLoginTime"),

        sidebarSecurityStatus:
            $("sidebarSecurityStatus"),

        logoutBtn: $("logoutBtn"),
        profileLogoutBtn: $("profileLogoutBtn"),

        logoutDialog: $("logoutDialog"),
        cancelLogoutBtn: $("cancelLogoutBtn"),
        confirmLogoutBtn: $("confirmLogoutBtn"),
        logoutMessage: $("logoutMessage"),

        sessionExpiredDialog:
            $("sessionExpiredDialog"),

        quickTransferForm: $("quickTransferForm"),
        transferFields: $("transferFields"),
        transferSubmitBtn: $("transferSubmitBtn"),
        confirmTransferBtn: $("confirmTransferBtn"),

        toastContainer: $("toastContainer")

    };

    /* ==========================================
       3. APPLICATION STATE
       ========================================== */

    const state = {

        user: null,

        dashboard: null,

        notifications: [],

        authenticated: false,

        balanceVisible: true,

        refreshing: false,

        loggingOut: false,

        sessionExpired: false,

        notificationsAvailable: false,

        dashboardAvailable: false,

        cashFlowChartInstance: null,

        spendingChartInstance: null,

        generation: 0

    };

    const activeRequests = new Set();

    /* ==========================================
       4. CUSTOM API ERROR
       ========================================== */

    class ApiError extends Error {

        constructor(message, status = 0) {

            super(message);

            this.name = "ApiError";

            this.status = status;

        }

    }

    /* ==========================================
       5. SAFE DOM UTILITIES
       ========================================== */

    function setText(element, value) {

        if (!element) return;

        element.textContent = String(value ?? "--");

    }

    function setHidden(element, hidden) {

        if (!element) return;

        element.hidden = hidden;

    }

    function setDisabled(element, disabled) {

        if (!element) return;

        element.disabled = disabled;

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

    function setStatus(element, text, type) {

        if (!element) return;

        element.classList.remove(

            "status-neutral",
            "status-success",
            "status-active",
            "status-verified",
            "status-pending",
            "status-warning",
            "status-danger",
            "status-error",
            "status-frozen",
            "status-completed",
            "status-failed"

        );

        const allowedTypes = [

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

        const safeType = allowedTypes.includes(type)
            ? type
            : "neutral";

        element.classList.add(`status-${safeType}`);

        setText(element, text);

    }

    /* ==========================================
       6. CURRENCY AND DATE FORMATTING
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

            value.trim() === ""

        ) {

            return null;

        }

        const number = Number(value);

        return Number.isFinite(number)

            ? number

            : null;

    }

    function formatCurrency(value) {

        const number = toNumber(value);

        if (number === null) return "--";

        return currencyFormatter.format(number);

    }

    function formatDate(value) {

        if (!value) return "Unavailable";

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {

            return "Unavailable";

        }

        return new Intl.DateTimeFormat(

            "en-IN",

            {

                day: "2-digit",

                month: "short",

                year: "numeric"

            }

        ).format(date);

    }

    function formatDateTime(value) {

        if (!value) return "Unavailable";

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {

            return "Unavailable";

        }

        return new Intl.DateTimeFormat(

            "en-IN",

            {

                dateStyle: "medium",

                timeStyle: "short"

            }

        ).format(date);

    }

    function updateCurrentDate() {

        const formatted = new Intl.DateTimeFormat(

            "en-IN",

            {

                weekday: "short",

                day: "numeric",

                month: "short",

                year: "numeric"

            }

        ).format(new Date());

        setText(elements.currentDate, formatted);

    }

    /* ==========================================
       7. SECURE HTTP REQUEST HANDLER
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

            if (response.status === 401) {

                throw new ApiError(

                    "Your session has expired.",

                    401

                );

            }

            if (response.status === 403) {

                throw new ApiError(

                    "Access denied or security token expired.",

                    403

                );

            }

            if (response.status === 404) {

                throw new ApiError(

                    "This service is not available yet.",

                    404

                );

            }

            if (response.status === 429) {

                throw new ApiError(

                    "Too many requests. Please try again later.",

                    429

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

                    "The request could not be completed.",

                    response.status

                );

            }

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

                "Unable to connect to NEXA BANK.",

                0

            );

        } finally {

            clearTimeout(timeout);

            activeRequests.delete(controller);

        }

    }

    /* ==========================================
       8. CSRF TOKEN PROTECTION
       ========================================== */

    async function loadCsrfToken() {

        const data = await requestJson(CONFIG.CSRF_URL);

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

        // Obtain a fresh CSRF token for every POST.

        const csrf = await loadCsrfToken();

        const headers = {

            [csrf.headerName]: csrf.token

        };

        const options = {

            method: "POST",

            headers

        };

        if (body !== null) {

            headers["Content-Type"] = "application/json";

            options.body = JSON.stringify(body);

        }

        return requestJson(url, options);

    }

    /* ==========================================
       9. DASHBOARD MESSAGE SYSTEM
       ========================================== */

    function showMessage(message, type = "info") {

        const element = elements.dashboardMessage;

        if (!element) return;

        element.classList.remove(

            "success",
            "error",
            "warning",
            "info"

        );

        element.classList.add(type);

        setText(element, message);

        setHidden(element, false);

    }

    function clearMessage() {

        setText(elements.dashboardMessage, "");

        setHidden(elements.dashboardMessage, true);

    }

    /* ==========================================
       10. TOAST NOTIFICATIONS
       ========================================== */

    function showToast(message, type = "info") {

        if (!elements.toastContainer) return;

        const allowedTypes = [

            "success",
            "error",
            "warning",
            "info"

        ];

        if (!allowedTypes.includes(type)) {

            type = "info";

        }

        const icons = {

            success: "fa-solid fa-circle-check",

            error: "fa-solid fa-circle-exclamation",

            warning: "fa-solid fa-triangle-exclamation",

            info: "fa-solid fa-circle-info"

        };

        const toast = createElement(

            "div",

            `toast ${type}`

        );

        const icon = createIcon(icons[type]);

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

        toast.append(icon, text, closeButton);

        const container = elements.toastContainer;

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
       11. RESPONSIVE SIDEBAR
       ========================================== */

    function openSidebar() {

        if (

            window.innerWidth >

            CONFIG.MOBILE_BREAKPOINT

        ) return;

        elements.sidebar?.classList.add("open");

        document.body.classList.add("sidebar-open");

        setHidden(elements.sidebarOverlay, false);

        elements.menuToggleBtn?.setAttribute(

            "aria-expanded",

            "true"

        );

        elements.closeSidebarBtn?.focus();

    }

    function closeSidebar(restoreFocus = false) {

        const wasOpen =

            document.body.classList.contains("sidebar-open");

        elements.sidebar?.classList.remove("open");

        document.body.classList.remove("sidebar-open");

        setHidden(elements.sidebarOverlay, true);

        elements.menuToggleBtn?.setAttribute(

            "aria-expanded",

            "false"

        );

        if (restoreFocus && wasOpen) {

            elements.menuToggleBtn?.focus();

        }

    }

    /* ==========================================
       12. PROFILE AND NOTIFICATION PANELS
       ========================================== */

    function closeProfilePanel() {

        setHidden(elements.profilePanel, true);

        elements.profileBtn?.setAttribute(

            "aria-expanded",

            "false"

        );

    }

    function closeNotificationPanel() {

        setHidden(elements.notificationPanel, true);

        elements.notificationBtn?.setAttribute(

            "aria-expanded",

            "false"

        );

    }

    function toggleProfilePanel() {

        if (!elements.profilePanel) return;

        const shouldOpen = elements.profilePanel.hidden;

        closeNotificationPanel();

        setHidden(elements.profilePanel, !shouldOpen);

        elements.profileBtn?.setAttribute(

            "aria-expanded",

            String(shouldOpen)

        );

    }

    function toggleNotificationPanel() {

        if (!elements.notificationPanel) return;

        const shouldOpen =

            elements.notificationPanel.hidden;

        closeProfilePanel();

        setHidden(

            elements.notificationPanel,

            !shouldOpen

        );

        elements.notificationBtn?.setAttribute(

            "aria-expanded",

            String(shouldOpen)

        );

    }

    /* ==========================================
       13. AUTHENTICATED USER PROFILE
       ========================================== */

    function getInitials(name) {

        if (typeof name !== "string") return "U";

        const initials = name

            .trim()

            .split(/\s+/)

            .filter(Boolean)

            .slice(0, 2)

            .map(part => Array.from(part)[0])

            .join("")

            .toUpperCase();

        return initials || "U";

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

    function renderUserProfile(user) {

        const fullName = user.fullName;

        const initials = getInitials(fullName);

        const firstName = fullName.trim().split(/\s+/)[0];

        const role = user.role === "ADMIN"

            ? "Administrator"

            : "Customer";

        const maskedMobile = user.maskedMobile ||

            maskMobile(user.mobile);

        const maskedEmail = user.maskedEmail ||

            maskEmail(user.email);

        setText(elements.profileName, fullName);

        setText(elements.profilePanelName, fullName);

        setText(elements.welcomeName, firstName);

        setText(elements.profileRole, role);

        setText(elements.profileAvatar, initials);

        setText(elements.profilePanelAvatar, initials);

        setText(elements.profileEmail, maskedEmail);

        setText(elements.profileMobile, maskedMobile);

        setText(elements.maskedMobile, maskedMobile);

        setText(elements.maskedEmail, maskedEmail);

        setText(

            elements.mobileVerificationStatus,

            user.mobileVerified === true

                ? "Mobile number verified"

                : "Mobile number not verified"

        );

        setText(

            elements.emailVerificationStatus,

            user.emailVerified === true

                ? "Email address verified"

                : "Email address not verified"

        );

        setStatus(

            elements.mobileStatus,

            user.mobileVerified === true

                ? "Verified"

                : "Not verified",

            user.mobileVerified === true

                ? "success"

                : "warning"

        );

        setStatus(

            elements.emailStatus,

            user.emailVerified === true

                ? "Verified"

                : "Not verified",

            user.emailVerified === true

                ? "success"

                : "warning"

        );

        setStatus(

            elements.sessionStatus,

            "Active",

            "success"

        );

        setText(

            elements.sidebarSecurityStatus,

            "Authenticated session"

        );

        setText(

            elements.lastLoginTime,

            formatDateTime(user.lastLogin)

        );

        const admin = user.role === "ADMIN";

        setHidden(elements.adminNavigation, !admin);

        // Admin page is not implemented yet.

        setHidden(elements.adminDashboardLink, true);

    }

    async function loadUserProfile(generation) {

        const data = await requestJson(

            CONFIG.PROFILE_URL

        );

        if (generation !== state.generation) return false;

        const user = data.user || data;

        if (

            data.success === false ||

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

            user.mobileVerified !== true ||

            user.emailVerified !== true ||

            user.accountStatus !== "ACTIVE"

        ) {

            throw new ApiError(

                "Account verification or access is incomplete.",

                403

            );

        }

        state.user = user;

        state.authenticated = true;

        renderUserProfile(user);

        return true;

    }

    /* ==========================================
       14. ACCOUNT BALANCE VISIBILITY
       ========================================== */

    function renderFinancialSummary(summary = {}) {

        const fields = [

            [elements.totalBalance, summary.totalBalance],

            [elements.monthlyIncome, summary.monthlyIncome],

            [elements.monthlyExpenses, summary.monthlyExpenses],

            [elements.totalSavings, summary.totalSavings]

        ];

        fields.forEach(([element, value]) => {

            setText(

                element,

                state.balanceVisible

                    ? formatCurrency(value)

                    : "₹ ••••••"

            );

        });

        setText(

            elements.incomeComparison,

            state.balanceVisible

                ? summary.incomeComparison || "No data available"

                : "Hidden"

        );

        setText(

            elements.expenseComparison,

            state.balanceVisible

                ? summary.expenseComparison || "No data available"

                : "Hidden"

        );

    }

    function toggleBalanceVisibility() {

        state.balanceVisible = !state.balanceVisible;

        renderFinancialSummary(

            state.dashboard?.summary || {}

        );

        elements.balanceVisibilityIcon?.classList.toggle(

            "fa-eye",

            state.balanceVisible

        );

        elements.balanceVisibilityIcon?.classList.toggle(

            "fa-eye-slash",

            !state.balanceVisible

        );

        elements.toggleBalanceBtn?.setAttribute(

            "aria-pressed",

            String(!state.balanceVisible)

        );

        elements.toggleBalanceBtn?.setAttribute(

            "aria-label",

            state.balanceVisible

                ? "Hide account balance"

                : "Show account balance"

        );

    }

    /* ==========================================
       15. VIRTUAL DEBIT CARD
       ========================================== */

    function renderDebitCard(card) {

        if (!card || card.issued !== true) {

            setText(

                elements.debitCardNumber,

                "•••• •••• •••• ••••"

            );

            setText(elements.cardHolderName, "NOT ISSUED");

            setText(elements.cardExpiry, "--/--");

            setStatus(

                elements.cardStatus,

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

            elements.debitCardNumber,

            `•••• •••• •••• ${lastFour}`

        );

        setText(

            elements.cardHolderName,

            card.holderName || "Unavailable"

        );

        const expiry =

            typeof card.expiry === "string" &&

            /^(0[1-9]|1[0-2])\/\d{2}$/.test(card.expiry)

                ? card.expiry

                : "--/--";

        setText(elements.cardExpiry, expiry);

        const statuses = {

            ACTIVE: ["Active", "success"],

            FROZEN: ["Frozen", "warning"],

            BLOCKED: ["Blocked", "danger"],

            EXPIRED: ["Expired", "danger"]

        };

        const status = Object.hasOwn(statuses, card.status)

            ? statuses[card.status]

            : ["Unavailable", "neutral"];

        setStatus(

            elements.cardStatus,

            status[0],

            status[1]

        );

    }

    /* ==========================================
       16. EMPTY STATE GENERATOR
       ========================================== */

    function createEmptyState(iconClass, message) {

        const container = createElement(

            "div",

            "empty-state"

        );

        container.append(

            createIcon(iconClass),

            createElement("p", "", message)

        );

        return container;

    }

    /* ==========================================
       17. RECENT TRANSACTIONS
       ========================================== */

    function renderTransactions(transactions = []) {

        const table = elements.transactionTableBody;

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

            if (!transaction || typeof transaction !== "object") {

                return;

            }

            const row = createElement("tr");

            const descriptionCell = createElement("td");

            const info = createElement(

                "div",

                "transaction-info"

            );

            const credit = transaction.type === "CREDIT";

            const debit = transaction.type === "DEBIT";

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

            const amount = toNumber(transaction.amount);

            let formattedAmount = "--";

            if (amount !== null) {

                formattedAmount =

                    (credit ? "+" : debit ? "−" : "") +

                    formatCurrency(Math.abs(amount));

            }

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

            const badge = createElement("span");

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

            setStatus(badge, status[0], status[1]);

            statusCell.appendChild(badge);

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
       18. CHART.JS UTILITIES
       ========================================== */

    function destroyCharts() {

        if (state.cashFlowChartInstance) {

            state.cashFlowChartInstance.destroy();

            state.cashFlowChartInstance = null;

        }

        if (state.spendingChartInstance) {

            state.spendingChartInstance.destroy();

            state.spendingChartInstance = null;

        }

    }

    function chartAvailable() {

        return typeof window.Chart === "function";

    }

    function validChartNumber(value) {

        const number = toNumber(value);

        return number !== null && number >= 0;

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
       19. CASH FLOW ANALYTICS
       ========================================== */

    function renderCashFlow(data) {

        if (state.cashFlowChartInstance) {

            state.cashFlowChartInstance.destroy();

            state.cashFlowChartInstance = null;

        }

        setHidden(elements.cashFlowChart, true);

        setHidden(elements.cashFlowEmpty, false);

        if (

            !chartAvailable() ||

            !elements.cashFlowChart ||

            !Array.isArray(data) ||

            data.length === 0

        ) return;

        const validData = data.filter(item =>

            item &&

            typeof item.label === "string" &&

            validChartNumber(item.income) &&

            validChartNumber(item.expenses)

        ).slice(0, 366);

        if (!validData.length) return;

        setHidden(elements.cashFlowEmpty, true);

        setHidden(elements.cashFlowChart, false);

        try {

            state.cashFlowChartInstance = new window.Chart(

                elements.cashFlowChart,

                {

                    type: "bar",

                    data: {

                        labels: validData.map(item => item.label),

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

                        animation: window.matchMedia(

                            "(prefers-reduced-motion: reduce)"

                        ).matches ? false : {

                            duration: 500

                        },

                        plugins: {

                            legend: {

                                display: false

                            },

                            tooltip: {

                                callbacks: {

                                    label(context) {

                                        return context.dataset.label +

                                            ": " +

                                            formatCurrency(context.parsed.y);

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

                                    color: "#94a3b8",

                                    callback(value) {

                                        return new Intl.NumberFormat(

                                            "en-IN",

                                            {

                                                style: "currency",

                                                currency: "INR",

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

            window.Chart.getChart(

                elements.cashFlowChart

            )?.destroy();

            setHidden(elements.cashFlowChart, true);

            setHidden(elements.cashFlowEmpty, false);

            showToast(

                "Unable to display cash flow analytics.",

                "warning"

            );

        }

    }

    /* ==========================================
       20. SPENDING BREAKDOWN CHART
       ========================================== */

    function renderSpendingChart(data) {

        if (state.spendingChartInstance) {

            state.spendingChartInstance.destroy();

            state.spendingChartInstance = null;

        }

        elements.spendingLegend?.replaceChildren();

        setHidden(elements.spendingChart, true);

        setHidden(elements.spendingChartEmpty, false);

        if (

            !chartAvailable() ||

            !elements.spendingChart ||

            !Array.isArray(data)

        ) return;

        const validData = data.filter(item =>

            item &&

            typeof item.category === "string" &&

            validChartNumber(item.amount) &&

            Number(item.amount) > 0

        ).slice(0, 30);

        if (!validData.length) return;

        setHidden(elements.spendingChartEmpty, true);

        setHidden(elements.spendingChart, false);

        try {

            state.spendingChartInstance = new window.Chart(

                elements.spendingChart,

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

                        animation: window.matchMedia(

                            "(prefers-reduced-motion: reduce)"

                        ).matches ? false : {

                            duration: 500

                        },

                        plugins: {

                            legend: {

                                display: false

                            },

                            tooltip: {

                                callbacks: {

                                    label(context) {

                                        return context.label +

                                            ": " +

                                            formatCurrency(context.parsed);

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

                elements.spendingLegend?.appendChild(row);

            });

        } catch {

            window.Chart.getChart(

                elements.spendingChart

            )?.destroy();

            setHidden(elements.spendingChart, true);

            setHidden(elements.spendingChartEmpty, false);

            showToast(

                "Unable to display spending analytics.",

                "warning"

            );

        }

    }

    /* ==========================================
       21. DASHBOARD API INTEGRATION
       ========================================== */

    function renderDashboard(data) {

        renderFinancialSummary(data.summary || {});

        renderDebitCard(data.debitCard || null);

        renderTransactions(data.recentTransactions || []);

        renderCashFlow(data.cashFlow || []);

        renderSpendingChart(data.spendingBreakdown || []);

    }

    async function loadDashboardData(generation) {

        try {

            const period = elements.analyticsPeriod?.value

                || "30d";

            const allowedPeriods = [

                "7d", "30d", "90d", "1y"

            ];

            const safePeriod = allowedPeriods.includes(period)

                ? period

                : "30d";

            const data = await requestJson(

                CONFIG.DASHBOARD_URL +

                "?period=" +

                encodeURIComponent(safePeriod)

            );

            if (generation !== state.generation) return;

            if (data.success !== true) {

                throw new ApiError(

                    "Unable to load dashboard data."

                );

            }

            state.dashboard = data.dashboard || data;

            state.dashboardAvailable = true;

            renderDashboard(state.dashboard);

            setDisabled(elements.analyticsPeriod, false);

        } catch (error) {

            if (generation !== state.generation) return;

            if (error.status === 401) throw error;

            state.dashboard = null;

            state.dashboardAvailable = false;

            renderDashboard({});

            setDisabled(elements.analyticsPeriod, true);

            showMessage(

                "Financial services are currently unavailable. " +

                "No simulated account data has been generated.",

                "info"

            );

        }

    }

    /* ==========================================
       22. NOTIFICATION RENDERING
       ========================================== */

    function renderNotifications() {

        const list = elements.notificationList;

        if (!list) return;

        list.replaceChildren();

        const unreadCount = state.notifications.filter(

            notification => notification.read === false

        ).length;

        setText(

            elements.notificationCount,

            unreadCount > 99 ? "99+" : unreadCount

        );

        setHidden(

            elements.notificationCount,

            unreadCount === 0

        );

        setDisabled(

            elements.markAllReadBtn,

            !state.notificationsAvailable ||

            unreadCount === 0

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

        state.notifications.slice(0, 50).forEach(notification => {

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

        });

    }

    async function loadNotifications(generation) {

        try {

            const data = await requestJson(

                CONFIG.NOTIFICATIONS_URL

            );

            if (generation !== state.generation) return;

            if (

                data.success !== true ||

                !Array.isArray(data.notifications)

            ) {

                throw new ApiError(

                    "Invalid notification response."

                );

            }

            state.notifications = data.notifications.filter(

                item => item && typeof item === "object"

            ).slice(0, 100);

            state.notificationsAvailable = true;

        } catch (error) {

            if (generation !== state.generation) return;

            if (error.status === 401) throw error;

            state.notifications = [];

            state.notificationsAvailable = false;

        }

        renderNotifications();

    }

    async function markAllNotificationsRead() {

        if (

            !state.authenticated ||

            !state.notificationsAvailable ||

            state.loggingOut ||

            state.refreshing

        ) return;

        const generation = state.generation;

        setDisabled(elements.markAllReadBtn, true);

        try {

            const data = await securePost(

                CONFIG.MARK_NOTIFICATIONS_URL

            );

            if (generation !== state.generation) return;

            if (data.success !== true) {

                throw new ApiError(

                    "Unable to update notifications."

                );

            }

            await loadNotifications(generation);

            if (generation !== state.generation) return;

            showToast(

                "Notifications marked as read.",

                "success"

            );

        } catch (error) {

            if (generation !== state.generation) return;

            if (error.status === 401) {

                handleSessionExpired();

            } else {

                showToast(error.message, "error");

            }

        } finally {

            if (generation === state.generation) {

                renderNotifications();

            }

        }

    }

    /* ==========================================
       23. DISABLE UNIMPLEMENTED BANKING FEATURES
       ========================================== */

    function disableUnavailableFeatures() {

        document.querySelectorAll(

            "[data-feature]"

        ).forEach(button => {

            button.disabled = true;

        });

        const unavailableButtons = [

            "welcomeTransferBtn",

            "welcomeAccountsBtn",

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

            setDisabled($(id), true);

        });

        setDisabled(elements.transferFields, true);

        setText(

            $("transferAvailability"),

            "Transfer service is not available yet. " +

            "Banking backend integration is pending."

        );

    }

    /* ==========================================
       24. SENSITIVE DATA CLEANUP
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

        state.dashboardAvailable = false;

        state.notificationsAvailable = false;

        destroyCharts();

        closeSidebar();

        closeProfilePanel();

        closeNotificationPanel();

        renderFinancialSummary({});

        renderDebitCard(null);

        renderTransactions([]);

        renderNotifications();

        const privateFields = [

            elements.profileName,

            elements.profilePanelName,

            elements.profileEmail,

            elements.profileMobile,

            elements.maskedEmail,

            elements.maskedMobile,

            elements.lastLoginTime,

            elements.welcomeName

        ];

        privateFields.forEach(element => {

            setText(element, "--");

        });

        setText(elements.profileAvatar, "U");

        setText(elements.profilePanelAvatar, "U");

        setHidden(elements.adminNavigation, true);

        elements.spendingLegend?.replaceChildren();

        elements.quickTransferForm?.reset();

        elements.toastContainer?.replaceChildren();

        disableUnavailableFeatures();

    }

    /* ==========================================
       25. SESSION EXPIRY HANDLING
       ========================================== */

    function handleSessionExpired() {

        if (state.sessionExpired) return;

        state.sessionExpired = true;

        setHidden(elements.dashboardApp, true);

        setHidden(elements.appLoader, true);

        clearSensitiveData();

        if (elements.logoutDialog?.open) {

            elements.logoutDialog.close();

        }

        const transferDialog = $("transferDialog");

        if (transferDialog?.open) {

            transferDialog.close();

        }

        if (

            elements.sessionExpiredDialog &&

            typeof elements.sessionExpiredDialog.showModal

                === "function"

        ) {

            if (!elements.sessionExpiredDialog.open) {

                elements.sessionExpiredDialog.showModal();

            }

        } else {

            window.location.replace(CONFIG.LOGIN_URL);

        }

    }

    /* ==========================================
       26. SECURE LOGOUT CONFIRMATION
       ========================================== */

    function openLogoutDialog() {

        if (

            state.loggingOut ||

            state.sessionExpired

        ) return;

        closeProfilePanel();

        closeNotificationPanel();

        setText(elements.logoutMessage, "");

        elements.logoutMessage?.classList.remove("error");

        if (

            elements.logoutDialog &&

            typeof elements.logoutDialog.showModal

                === "function"

        ) {

            if (!elements.logoutDialog.open) {

                elements.logoutDialog.showModal();

            }

        } else if (

            window.confirm("End your banking session?")

        ) {

            performLogout();

        }

    }

    function closeLogoutDialog() {

        if (state.loggingOut) return;

        if (elements.logoutDialog?.open) {

            elements.logoutDialog.close();

        }

    }

    /* ==========================================
       27. CSRF-PROTECTED SECURE LOGOUT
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

        setDisabled(elements.confirmLogoutBtn, true);

        setDisabled(elements.cancelLogoutBtn, true);

        setDisabled(elements.logoutBtn, true);

        setDisabled(elements.profileLogoutBtn, true);

        elements.confirmLogoutBtn?.classList.add("loading");

        setText(

            elements.logoutMessage,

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

            setHidden(elements.dashboardApp, true);

            clearSensitiveData();

            window.location.replace(CONFIG.LOGIN_URL);

        } catch (error) {

            if (error.status === 401) {

                handleSessionExpired();

                return;

            }

            // Never claim logout succeeded if the server
            // did not confirm session termination.

            const message = error.status === 403

                ? "Security token rejected. Please try logout again."

                : "Logout could not be confirmed. Please try again.";

            setText(elements.logoutMessage, message);

            elements.logoutMessage?.classList.add("error");

            showToast(message, "error");

        } finally {

            state.loggingOut = false;

            elements.confirmLogoutBtn?.classList.remove(

                "loading"

            );

            setDisabled(elements.confirmLogoutBtn, false);

            setDisabled(elements.cancelLogoutBtn, false);

            setDisabled(elements.logoutBtn, false);

            setDisabled(elements.profileLogoutBtn, false);

        }

    }

    /* ==========================================
       28. DASHBOARD LOADING STATE
       ========================================== */

    function showApplication() {

        setHidden(elements.appLoader, true);

        setHidden(elements.dashboardApp, false);

    }

    function showInitializationError(error) {

        const loader = elements.appLoader;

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

            error.status === 404

                ? "Authenticated profile API is not implemented yet."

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

        setHidden(loader, false);

        setHidden(elements.dashboardApp, true);

    }

    /* ==========================================
       29. DASHBOARD REFRESH
       ========================================== */

    async function refreshDashboard(manual = true) {

        if (

            state.refreshing ||

            state.loggingOut ||

            state.sessionExpired

        ) return;

        state.refreshing = true;

        const generation = ++state.generation;

        setDisabled(elements.refreshDashboardBtn, true);

        elements.refreshDashboardBtn?.classList.add(

            "loading"

        );

        elements.dashboardApp?.setAttribute(

            "aria-busy",

            "true"

        );

        clearMessage();

        try {

            // Profile endpoint must confirm authentication.
            // CSRF endpoint alone does not prove login.

            const verified = await loadUserProfile(generation);

            if (

                !verified ||

                generation !== state.generation

            ) return;

            showApplication();

            await Promise.all([

                loadDashboardData(generation),

                loadNotifications(generation)

            ]);

            if (generation !== state.generation) return;

            if (manual) {

                showToast(

                    state.dashboardAvailable

                        ? "Dashboard refreshed."

                        : "Profile refreshed. Financial services unavailable.",

                    state.dashboardAvailable

                        ? "success"

                        : "info"

                );

            }

        } catch (error) {

            if (generation !== state.generation) return;

            if (error.status === 401) {

                handleSessionExpired();

                return;

            }

            // Fail closed when session validation fails.

            setHidden(elements.dashboardApp, true);

            clearSensitiveData();

            showInitializationError(error);

        } finally {

            state.refreshing = false;

            elements.refreshDashboardBtn?.classList.remove(

                "loading"

            );

            setDisabled(elements.refreshDashboardBtn, false);

            elements.dashboardApp?.setAttribute(

                "aria-busy",

                "false"

            );

        }

    }

    /* ==========================================
       30. EVENT LISTENERS
       ========================================== */

    function registerEventListeners() {

        elements.menuToggleBtn?.addEventListener(

            "click",

            openSidebar

        );

        elements.closeSidebarBtn?.addEventListener(

            "click",

            () => closeSidebar(true)

        );

        elements.sidebarOverlay?.addEventListener(

            "click",

            () => closeSidebar(true)

        );

        elements.profileBtn?.addEventListener(

            "click",

            toggleProfilePanel

        );

        elements.notificationBtn?.addEventListener(

            "click",

            toggleNotificationPanel

        );

        elements.toggleBalanceBtn?.addEventListener(

            "click",

            toggleBalanceVisibility

        );

        elements.refreshDashboardBtn?.addEventListener(

            "click",

            () => refreshDashboard(true)

        );

        elements.analyticsPeriod?.addEventListener(

            "change",

            () => refreshDashboard(false)

        );

        elements.markAllReadBtn?.addEventListener(

            "click",

            markAllNotificationsRead

        );

        elements.logoutBtn?.addEventListener(

            "click",

            openLogoutDialog

        );

        elements.profileLogoutBtn?.addEventListener(

            "click",

            openLogoutDialog

        );

        elements.cancelLogoutBtn?.addEventListener(

            "click",

            closeLogoutDialog

        );

        elements.confirmLogoutBtn?.addEventListener(

            "click",

            performLogout

        );

        elements.logoutDialog?.addEventListener(

            "cancel",

            event => {

                if (state.loggingOut) {

                    event.preventDefault();

                }

            }

        );

        elements.sessionExpiredDialog?.addEventListener(

            "cancel",

            event => {

                event.preventDefault();

                window.location.replace(CONFIG.LOGIN_URL);

            }

        );

        elements.quickTransferForm?.addEventListener(

            "submit",

            event => {

                event.preventDefault();

                showToast(

                    "Transfer service is not available yet.",

                    "info"

                );

            }

        );

        document.addEventListener("click", event => {

            if (!(event.target instanceof Element)) return;

            if (!event.target.closest(".profile-wrapper")) {

                closeProfilePanel();

            }

            if (!event.target.closest(".notification-wrapper")) {

                closeNotificationPanel();

            }

        });

        document.addEventListener("keydown", event => {

            if (event.key !== "Escape") return;

            if (

                elements.logoutDialog?.open ||

                elements.sessionExpiredDialog?.open

            ) return;

            closeSidebar(true);

            if (!elements.profilePanel?.hidden) {

                closeProfilePanel();

                elements.profileBtn?.focus();

            }

            if (!elements.notificationPanel?.hidden) {

                closeNotificationPanel();

                elements.notificationBtn?.focus();

            }

        });

        window.addEventListener("resize", () => {

            if (

                window.innerWidth >

                CONFIG.MOBILE_BREAKPOINT

            ) {

                closeSidebar();

            }

        });

        window.addEventListener("online", () => {

            if (!state.sessionExpired && !state.loggingOut) {

                refreshDashboard(false);

            }

        });

        window.addEventListener("offline", () => {

            showToast(

                "Internet connection unavailable.",

                "warning"

            );

        });

        // Revalidate when the user returns to the tab.
        // No continuous polling that extends idle sessions.

        document.addEventListener(

            "visibilitychange",

            () => {

                if (

                    document.visibilityState === "visible" &&

                    !state.sessionExpired &&

                    !state.loggingOut

                ) {

                    refreshDashboard(false);

                }

            }

        );

        // Prevent stale banking data from being restored
        // through the browser back-forward cache.

        window.addEventListener("pagehide", () => {

            setHidden(elements.dashboardApp, true);

            clearSensitiveData();

        });

        window.addEventListener("pageshow", event => {

            if (event.persisted) {

                window.location.reload();

            }

        });

    }

    /* ==========================================
       31. APPLICATION INITIALIZATION
       ========================================== */

    async function initializeDashboard() {

        updateCurrentDate();

        disableUnavailableFeatures();

        setDisabled(elements.analyticsPeriod, true);

        setDisabled(elements.markAllReadBtn, true);

        registerEventListeners();

        await refreshDashboard(false);

    }

    initializeDashboard();

});

/* ==========================================
   END OF NEXA BANK DASHBOARD CONTROLLER
   ========================================== */
