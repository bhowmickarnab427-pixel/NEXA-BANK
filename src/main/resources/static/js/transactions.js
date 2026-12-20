/* ==========================================
   NEXA BANK
   TRANSACTION HISTORY MANAGEMENT
========================================== */

"use strict";

document.addEventListener("DOMContentLoaded", () => {

    /* ======================================
       1. API ENDPOINTS
    ====================================== */

    const API = Object.freeze({

        PROFILE: "/api/user/me",

        ACCOUNTS: "/api/accounts",

        HISTORY: "/api/transactions/history",

        DETAILS: "/api/transactions/",

        CSRF: "/api/auth/csrf",

        LOGOUT: "/api/auth/logout"

    });

    /* ======================================
       2. APPLICATION STATE
    ====================================== */

    const state = {

        user: null,

        accounts: [],

        transactions: [],

        summary: null,

        selectedTransaction: null,

        filters: {},

        page: 0,

        size: 20,

        totalPages: 0,

        totalElements: 0,

        loading: false,

        refreshing: false,

        loggingOut: false,

        sessionExpired: false,

        hideBalance: false,

        generation: 0,

        detailsRequest: 0

    };

    const activeRequests = new Set();

    const $ = id => document.getElementById(id);

    const referencePattern = /^NEXA-[A-F0-9]{32}$/;

    /* ======================================
       3. COMMON HELPERS
    ====================================== */

    function setText(id, value) {

        const element = $(id);

        if (element) {

            element.textContent = String(value ?? "—");

        }

    }

    function show(id, visible = true) {

        const element = $(id);

        if (element) {

            element.hidden = !visible;

        }

    }

    function disable(id, disabled = true) {

        const element = $(id);

        if (element) {

            element.disabled = disabled;

        }

    }

    function isBusy() {

        return state.loading ||

            state.refreshing ||

            state.loggingOut ||

            state.sessionExpired;

    }

    function validId(value) {

        return Number.isSafeInteger(value) && value > 0;

    }

    function validCount(value) {

        return Number.isSafeInteger(value) && value >= 0;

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

    /* ======================================
       4. FINANCIAL PRECISION
    ====================================== */

    function toPaise(value) {

        if (typeof value === "number") {

            if (

                !Number.isFinite(value) ||

                Math.abs(value) >= 2 ** 46

            ) {

                throw new Error("Invalid financial value.");

            }

            value = String(value);

        }

        if (

            typeof value !== "string" ||

            !/^-?\d{1,19}(\.\d{1,2})?$/.test(value)

        ) {

            throw new Error("Invalid financial precision.");

        }

        const negative = value.startsWith("-");

        const unsigned = negative

            ? value.slice(1)

            : value;

        const [whole, fraction = ""] = unsigned.split(".");

        const amount =

            BigInt(whole) * 100n +

            BigInt(fraction.padEnd(2, "0"));

        return negative ? -amount : amount;

    }

    function formatMoney(value, signed = false) {

        if (state.hideBalance) {

            return "₹ ••••••";

        }

        try {

            const amount = toPaise(value);

            const negative = amount < 0n;

            const absolute = negative ? -amount : amount;

            const whole = absolute / 100n;

            const fraction = String(

                absolute % 100n

            ).padStart(2, "0");

            const formatted = new Intl.NumberFormat(

                "en-IN"

            ).format(whole);

            const prefix = negative

                ? "−"

                : signed && amount > 0n

                    ? "+"

                    : "";

            return `${prefix}₹${formatted}.${fraction}`;

        } catch {

            return "—";

        }

    }

    function formatTransactionAmount(transaction) {

        if (state.hideBalance) {

            return "₹ ••••••";

        }

        const amount = formatMoney(transaction.amount);

        return transaction.transactionType === "DEPOSIT"

            ? `+${amount}`

            : `−${amount}`;

    }

    function formatCount(value) {

        return validCount(value)

            ? new Intl.NumberFormat("en-IN").format(value)

            : "—";

    }

    /* ======================================
       5. DATE AND TIME HELPERS
    ====================================== */

    function formatDate(value) {

        if (typeof value !== "string") {

            return "—";

        }

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {

            return "—";

        }

        return new Intl.DateTimeFormat("en-IN", {

            day: "2-digit",

            month: "short",

            year: "numeric",

            hour: "2-digit",

            minute: "2-digit",

            hour12: true

        }).format(date);

    }

    function localDateString(date) {

        const year = date.getFullYear();

        const month = String(

            date.getMonth() + 1

        ).padStart(2, "0");

        const day = String(

            date.getDate()

        ).padStart(2, "0");

        return `${year}-${month}-${day}`;

    }

    function parseDateOnly(value) {

        if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {

            throw new Error("Please select a valid date.");

        }

        const date = new Date(`${value}T00:00:00`);

        if (

            Number.isNaN(date.getTime()) ||

            localDateString(date) !== value

        ) {

            throw new Error("Please select a valid date.");

        }

        return date;

    }

    function calculateDateRange(preset) {

        const today = new Date();

        today.setHours(0, 0, 0, 0);

        if (preset === "all") {

            return {};

        }

        let start;

        let end;

        if (preset === "custom") {

            start = parseDateOnly($("startDate").value);

            end = parseDateOnly($("endDate").value);

            if (start > end) {

                throw new Error(

                    "From Date must not be after To Date."

                );

            }

            if (end > today) {

                throw new Error(

                    "Future dates are not allowed."

                );

            }

        } else {

            const days = {

                today: 1,

                "7d": 7,

                "30d": 30,

                "90d": 90

            }[preset];

            if (!days) {

                throw new Error("Invalid date range.");

            }

            start = new Date(today);

            start.setDate(

                start.getDate() - days + 1

            );

            end = new Date(today);

        }

        // Exclusive upper boundary.

        end.setDate(end.getDate() + 1);

        return {

            startDate:

                `${localDateString(start)}T00:00:00`,

            endDate:

                `${localDateString(end)}T00:00:00`

        };

    }

    /* ======================================
       6. STATUS MESSAGES
    ====================================== */

    function showMessage(id, message, type = "info") {

        const element = $(id);

        if (!element) return;

        element.className = `message ${type}`;

        element.textContent = message;

        element.hidden = false;

    }

    function clearMessage(id) {

        const element = $(id);

        if (!element) return;

        element.textContent = "";

        element.hidden = true;

    }

    function toast(message, type = "info") {

        if (state.sessionExpired) return;

        const element = createElement(

            "div",

            `toast ${type}`,

            message

        );

        $("toastContainer").appendChild(element);

        setTimeout(() => {

            element.remove();

        }, 4000);

    }

    /* ======================================
       7. SECURE API REQUEST
    ====================================== */

    async function requestJson(url, options = {}) {

        const generation = state.generation;

        const controller = new AbortController();

        activeRequests.add(controller);

        const timeout = setTimeout(() => {

            controller.abort();

        }, 20000);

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

            if (generation !== state.generation) {

                throw new Error("Request cancelled.");

            }

            if (response.status === 401) {

                expireSession();

                throw new Error("Session expired.");

            }

            if (response.status === 403) {

                throw new Error("Access denied.");

            }

            const contentType =

                response.headers.get("content-type") || "";

            if (!contentType.includes("application/json")) {

                throw new Error("Invalid server response.");

            }

            const data = await response.json();

            if (generation !== state.generation) {

                throw new Error("Request cancelled.");

            }

            if (!response.ok || data.success === false) {

                const error = new Error(

                    "Unable to complete the request."

                );

                error.code = data.errorCode;

                throw error;

            }

            return data;

        } finally {

            clearTimeout(timeout);

            activeRequests.delete(controller);

        }

    }

    async function securePost(url) {

        const generation = state.generation;

        const csrf = await requestJson(API.CSRF);

        if (

            typeof csrf.token !== "string" ||

            !csrf.token ||

            csrf.headerName !== "X-CSRF-TOKEN"

        ) {

            throw new Error("Security token unavailable.");

        }

        if (generation !== state.generation) {

            throw new Error("Request cancelled.");

        }

        return requestJson(url, {

            method: "POST",

            headers: {

                "X-CSRF-TOKEN": csrf.token

            }

        });

    }

    function cancelRequests() {

        state.generation++;

        state.detailsRequest++;

        activeRequests.forEach(controller => {

            controller.abort();

        });

        activeRequests.clear();

    }

    /* ======================================
       8. USER PROFILE
    ====================================== */

    async function loadProfile() {

        const data = await requestJson(API.PROFILE);

        if (

            data.success !== true ||

            data.authenticated !== true ||

            !data.user ||

            typeof data.user.fullName !== "string" ||

            data.user.emailVerified !== true ||

            data.user.accountStatus !== "ACTIVE" ||

            data.user.termsAccepted !== true ||

            !["USER", "ADMIN"].includes(data.user.role)

        ) {

            throw new Error("Invalid customer session.");

        }

        state.user = data.user;

        setText("profileName", state.user.fullName);

        setText(

            "profileRole",

            state.user.role === "ADMIN"

                ? "Administrator"

                : "Personal Banking"

        );

        const initials = state.user.fullName

            .trim()

            .split(/\s+/)

            .slice(0, 2)

            .map(name => name.charAt(0).toUpperCase())

            .join("");

        setText("profileAvatar", initials || "U");

        show(

            "adminNavBtn",

            state.user.role === "ADMIN"

        );

    }

    /* ======================================
       9. ACCOUNT MANAGEMENT
    ====================================== */

    function validateAccount(account) {

        return account &&

            validId(account.id) &&

            ["SAVINGS", "CURRENT"].includes(

                account.accountType

            ) &&

            ["ACTIVE", "FROZEN", "CLOSED"].includes(

                account.accountStatus

            ) &&

            account.currency === "INR" &&

            /^XXXX XXXX \d{4}$/.test(

                account.maskedAccountNumber

            );

    }

    function accountTypeLabel(type) {

        return type === "SAVINGS"

            ? "Savings Account"

            : "Current Account";

    }

    async function loadAccounts() {

        const data = await requestJson(API.ACCOUNTS);

        if (

            data.success !== true ||

            !Array.isArray(data.accounts) ||

            data.accounts.length > 2 ||

            !data.accounts.every(validateAccount)

        ) {

            throw new Error("Invalid account information.");

        }

        const ids = new Set(

            data.accounts.map(account => account.id)

        );

        const types = new Set(

            data.accounts.map(account => account.accountType)

        );

        if (

            ids.size !== data.accounts.length ||

            types.size !== data.accounts.length

        ) {

            throw new Error("Duplicate account information.");

        }

        state.accounts = data.accounts;

        populateAccountOptions();

    }

    function populateAccountOptions() {

        const select = $("accountFilter");

        const previous = select.value;

        select.replaceChildren(

            new Option("All Accounts", "")

        );

        state.accounts.forEach(account => {

            const label =

                `${accountTypeLabel(account.accountType)} — ` +

                account.maskedAccountNumber;

            select.add(

                new Option(label, String(account.id))

            );

        });

        if (

            state.accounts.some(

                account => String(account.id) === previous

            )

        ) {

            select.value = previous;

        }

    }

    /* ======================================
       10. ACCOUNT URL INTEGRATION
    ====================================== */

    function readRequestedAccount() {

        const params = new URLSearchParams(

            window.location.search

        );

        const values = params.getAll("accountId");

        if (values.length === 0) {

            return;

        }

        if (

            values.length !== 1 ||

            !/^[1-9]\d{0,15}$/.test(values[0])

        ) {

            throw new Error("Invalid account selection.");

        }

        const accountId = Number(values[0]);

        if (

            !validId(accountId) ||

            !state.accounts.some(

                account => account.id === accountId

            )

        ) {

            throw new Error(

                "The requested account is unavailable."

            );

        }

        $("accountFilter").value = String(accountId);

        state.filters.accountId = accountId;

    }

    /* ======================================
       11. FILTER VALIDATION
    ====================================== */

    function readFilters() {

        const filters = {};

        const accountValue = $("accountFilter").value;

        const type = $("typeFilter").value;

        const reference = $("referenceSearch")

            .value.trim().toUpperCase();

        const preset = $("datePreset").value;

        if (accountValue) {

            const accountId = Number(accountValue);

            if (

                !validId(accountId) ||

                !state.accounts.some(

                    account => account.id === accountId

                )

            ) {

                throw new Error("Please select a valid account.");

            }

            filters.accountId = accountId;

        }

        if (type) {

            if (!["DEPOSIT", "WITHDRAWAL"].includes(type)) {

                throw new Error("Invalid transaction type.");

            }

            filters.type = type;

        }

        if (reference) {

            if (!referencePattern.test(reference)) {

                throw new Error(

                    "Please enter the complete NEXA transaction reference."

                );

            }

            filters.reference = reference;

        }

        Object.assign(

            filters,

            calculateDateRange(preset)

        );

        return filters;

    }

    function updateCustomDates() {

        const custom = $("datePreset").value === "custom";

        show("customDateFields", custom);

        disable("startDate", !custom);

        disable("endDate", !custom);

        $("startDate").required = custom;

        $("endDate").required = custom;

        const today = localDateString(new Date());

        $("startDate").max = today;

        $("endDate").max = today;

    }

    /* ======================================
       12. TRANSACTION VALIDATION
    ====================================== */

    function validateTransaction(transaction) {

        if (

            !transaction ||

            !validId(transaction.id) ||

            !validId(transaction.accountId) ||

            !referencePattern.test(

                transaction.transactionReference

            ) ||

            !["DEPOSIT", "WITHDRAWAL"].includes(

                transaction.transactionType

            ) ||

            !["SAVINGS", "CURRENT"].includes(

                transaction.accountType

            ) ||

            transaction.transactionStatus !== "COMPLETED" ||

            transaction.currency !== "INR" ||

            !/^XXXX XXXX \d{4}$/.test(

                transaction.maskedAccountNumber

            ) ||

            typeof transaction.createdAt !== "string" ||

            Number.isNaN(

                new Date(transaction.createdAt).getTime()

            )

        ) {

            return false;

        }

        const account = state.accounts.find(

            item => item.id === transaction.accountId

        );

        if (

            !account ||

            account.accountType !== transaction.accountType ||

            account.maskedAccountNumber !==

                transaction.maskedAccountNumber

        ) {

            return false;

        }

        if (

            transaction.description != null &&

            (

                typeof transaction.description !== "string" ||

                transaction.description.length > 255

            )

        ) {

            return false;

        }

        try {

            const amount = toPaise(transaction.amount);

            const previous = toPaise(

                transaction.previousBalance

            );

            const updated = toPaise(

                transaction.updatedBalance

            );

            if (

                amount <= 0n ||

                previous < 0n ||

                updated < 0n

            ) {

                return false;

            }

            const expected =

                transaction.transactionType === "DEPOSIT"

                    ? previous + amount

                    : previous - amount;

            return expected === updated;

        } catch {

            return false;

        }

    }

    /* ======================================
       13. SUMMARY VALIDATION
    ====================================== */

    function validateSummary(summary) {

        if (

            !summary ||

            summary.currency !== "INR" ||

            !validCount(summary.totalTransactions) ||

            !validCount(summary.depositCount) ||

            !validCount(summary.withdrawalCount)

        ) {

            return false;

        }

        try {

            const deposits = toPaise(summary.totalDeposits);

            const withdrawals = toPaise(

                summary.totalWithdrawals

            );

            const net = toPaise(summary.netCashFlow);

            return deposits >= 0n &&

                withdrawals >= 0n &&

                deposits - withdrawals === net &&

                summary.depositCount +

                summary.withdrawalCount ===

                    summary.totalTransactions;

        } catch {

            return false;

        }

    }

    /* ======================================
       14. HISTORY RESPONSE VALIDATION
    ====================================== */

    function validateHistory(data) {

        if (

            data.success !== true ||

            !Array.isArray(data.transactions) ||

            !data.transactions.every(validateTransaction) ||

            !validateSummary(data.summary) ||

            !validCount(data.page) ||

            !validCount(data.totalPages) ||

            !validCount(data.totalElements) ||

            data.page !== state.page ||

            data.size !== state.size ||

            data.transactions.length > state.size ||

            data.summary.totalTransactions !==

                data.totalElements ||

            typeof data.first !== "boolean" ||

            typeof data.last !== "boolean"

        ) {

            throw new Error("Invalid transaction history.");

        }

        if (

            data.totalPages !== Math.ceil(

                data.totalElements / state.size

            )

        ) {

            throw new Error("Invalid pagination.");

        }

        const ids = new Set(

            data.transactions.map(transaction => transaction.id)

        );

        if (ids.size !== data.transactions.length) {

            throw new Error("Duplicate transaction records.");

        }

        for (const transaction of data.transactions) {

            if (

                state.filters.accountId &&

                transaction.accountId !== state.filters.accountId

            ) {

                throw new Error("Account filter mismatch.");

            }

            if (

                state.filters.type &&

                transaction.transactionType !== state.filters.type

            ) {

                throw new Error("Transaction filter mismatch.");

            }

            if (

                state.filters.reference &&

                transaction.transactionReference !==

                    state.filters.reference

            ) {

                throw new Error("Reference filter mismatch.");

            }

        }

    }

    /* ======================================
       15. LOAD TRANSACTION HISTORY
    ====================================== */

    async function loadHistory() {

        const generation = state.generation;

        const params = new URLSearchParams();

        Object.entries(state.filters).forEach(

            ([key, value]) => {

                params.set(key, String(value));

            }

        );

        params.set("page", String(state.page));

        params.set("size", String(state.size));

        clearHistory();

        show("historyLoading");

        show("transactionTableWrapper", false);

        $("transactionTableWrapper")

            .setAttribute("aria-busy", "true");

        try {

            const data = await requestJson(

                `${API.HISTORY}?${params.toString()}`

            );

            validateHistory(data);

            if (

                data.totalPages > 0 &&

                state.page >= data.totalPages

            ) {

                state.page = data.totalPages - 1;

                return await loadHistory();

            }

            if (

                data.totalPages === 0 &&

                state.page !== 0

            ) {

                state.page = 0;

                return await loadHistory();

            }

            state.transactions = data.transactions;

            state.summary = data.summary;

            state.totalPages = data.totalPages;

            state.totalElements = data.totalElements;

            renderSummary();

            renderTransactions();

            renderPagination();

            renderActiveFilters();

        } finally {

            if (generation === state.generation) {

                show("historyLoading", false);

                $("transactionTableWrapper")

                    .setAttribute("aria-busy", "false");

            }

        }

    }

    /* ======================================
       16. RENDER FINANCIAL SUMMARY
    ====================================== */

    function renderSummary() {

        const summary = state.summary;

        if (!summary) {

            [

                "totalDeposits",

                "totalWithdrawals",

                "netCashFlow",

                "totalTransactions",

                "depositCount",

                "withdrawalCount"

            ].forEach(id => setText(id, "—"));

            return;

        }

        setText(

            "totalDeposits",

            formatMoney(summary.totalDeposits)

        );

        setText(

            "totalWithdrawals",

            formatMoney(summary.totalWithdrawals)

        );

        setText(

            "netCashFlow",

            formatMoney(summary.netCashFlow)

        );

        setText(

            "totalTransactions",

            formatCount(summary.totalTransactions)

        );

        setText(

            "depositCount",

            formatCount(summary.depositCount)

        );

        setText(

            "withdrawalCount",

            formatCount(summary.withdrawalCount)

        );

        const cashFlow = $("netCashFlow");

        cashFlow.classList.remove(

            "amount-positive",

            "amount-negative"

        );

        if (!state.hideBalance) {

            const net = toPaise(summary.netCashFlow);

            if (net < 0n) {

                cashFlow.classList.add("amount-negative");

            } else if (net > 0n) {

                cashFlow.classList.add("amount-positive");

            }

        }

        setText(

            "summaryPeriod",

            state.filters.startDate

                ? "Selected Period"

                : "All Time"

        );

    }

    /* ======================================
       17. RENDER TRANSACTION TABLE
    ====================================== */

    function renderTransactions() {

        const body = $("transactionsBody");

        body.replaceChildren();

        if (state.transactions.length === 0) {

            show("emptyState");

            show("transactionTableWrapper", false);

            setText(

                "transactionResultCount",

                "No matching transactions"

            );

            return;

        }

        show("emptyState", false);

        show("transactionTableWrapper");

        const fragment = document.createDocumentFragment();

        state.transactions.forEach(transaction => {

            const deposit =

                transaction.transactionType === "DEPOSIT";

            const row = document.createElement("tr");

            // Transaction information

            const infoCell = document.createElement("td");

            const info = createElement(

                "div",

                "transaction-info"

            );

            const icon = createElement(

                "div",

                `transaction-icon ${

                    deposit ? "deposit" : "withdrawal"

                }`

            );

            icon.appendChild(createIcon(

                deposit

                    ? "fa-solid fa-arrow-down"

                    : "fa-solid fa-arrow-up"

            ));

            const text = document.createElement("div");

            text.appendChild(createElement(

                "strong",

                "",

                deposit

                    ? "Deposit Money"

                    : "Withdrawal Money"

            ));

            info.append(icon, text);

            infoCell.appendChild(info);

            // Account information

            const accountCell = document.createElement("td");

            accountCell.append(

                createElement(

                    "strong",

                    "",

                    accountTypeLabel(transaction.accountType)

                ),

                createElement(

                    "small",

                    "account-subtitle",

                    transaction.maskedAccountNumber

                )

            );

            // Reference number

            const referenceCell = document.createElement("td");

            referenceCell.appendChild(createElement(

                "span",

                "transaction-reference",

                transaction.transactionReference

            ));

            // Date and time

            const dateCell = createElement(

                "td",

                "",

                formatDate(transaction.createdAt)

            );

            // Transaction amount

            const amountCell = createElement(

                "td",

                `transaction-amount financial-amount ${

                    deposit ? "amount-positive" : "amount-negative"

                }`,

                formatTransactionAmount(transaction)

            );

            // Status

            const statusCell = document.createElement("td");

            const status = createElement(

                "span",

                "status-badge status-completed",

                "Completed"

            );

            statusCell.appendChild(status);

            // View details button

            const actionCell = document.createElement("td");

            const button = createElement(

                "button",

                "view-details-btn",

                "View Details"

            );

            button.type = "button";

            button.disabled = isBusy();

            button.addEventListener("click", () => {

                openTransactionDetails(transaction.id);

            });

            actionCell.appendChild(button);

            row.append(

                infoCell,

                accountCell,

                referenceCell,

                dateCell,

                amountCell,

                statusCell,

                actionCell

            );

            fragment.appendChild(row);

        });

        body.appendChild(fragment);

        const start = state.page * state.size + 1;

        const end = start + state.transactions.length - 1;

        setText(

            "transactionResultCount",

            `Showing ${start}–${end} of ` +

            `${formatCount(state.totalElements)} transactions`

        );

    }

    /* ======================================
       18. PAGINATION
    ====================================== */

    function renderPagination() {

        show("pagination", state.totalPages > 0);

        setText(

            "currentPageNumber",

            state.page + 1

        );

        setText(

            "paginationInfo",

            `Page ${state.page + 1} of ${

                Math.max(1, state.totalPages)

            }`

        );

        const first = state.page === 0;

        const last =

            state.page >= state.totalPages - 1;

        disable("firstPageBtn", first || isBusy());

        disable("previousPageBtn", first || isBusy());

        disable("nextPageBtn", last || isBusy());

        disable("lastPageBtn", last || isBusy());

    }

    async function changePage(page) {

        if (

            isBusy() ||

            !validCount(page) ||

            page >= state.totalPages ||

            page > 10000 ||

            page === state.page

        ) {

            return;

        }

        state.page = page;

        await refreshHistory();

    }

    /* ======================================
       19. ACTIVE FILTER CHIPS
    ====================================== */

    function renderActiveFilters() {

        const container = $("activeFilters");

        container.replaceChildren();

        const filters = state.filters;

        const labels = [];

        if (filters.accountId) {

            const account = state.accounts.find(

                item => item.id === filters.accountId

            );

            if (account) {

                labels.push(

                    accountTypeLabel(account.accountType)

                );

            }

        }

        if (filters.type) {

            labels.push(

                filters.type === "DEPOSIT"

                    ? "Deposit"

                    : "Withdrawal"

            );

        }

        if (filters.reference) {

            labels.push(filters.reference);

        }

        if (filters.startDate && filters.endDate) {

            const end = new Date(filters.endDate);

            end.setDate(end.getDate() - 1);

            labels.push(

                filters.startDate.slice(0, 10) +

                " to " +

                localDateString(end)

            );

        }

        labels.forEach(label => {

            container.appendChild(createElement(

                "span",

                "filter-chip",

                label

            ));

        });

        container.hidden = labels.length === 0;

    }

    /* ======================================
       20. APPLY AND RESET FILTERS
    ====================================== */

    async function applyFilters(event) {

        event.preventDefault();

        if (isBusy()) return;

        clearMessage("filterMessage");

        try {

            state.filters = readFilters();

            state.page = 0;

            await refreshHistory();

        } catch (error) {

            showMessage(

                "filterMessage",

                error.message,

                "error"

            );

        }

    }

    async function resetFilters() {

        if (isBusy()) return;

        $("transactionFilterForm").reset();

        $("accountFilter").value = "";

        $("typeFilter").value = "";

        $("datePreset").value = "all";

        $("referenceSearch").value = "";

        $("startDate").value = "";

        $("endDate").value = "";

        updateCustomDates();

        state.filters = {};

        state.page = 0;

        clearMessage("filterMessage");

        await refreshHistory();

    }

    /* ======================================
       21. TRANSACTION DETAILS
    ====================================== */

    async function openTransactionDetails(transactionId) {

        if (

            isBusy() ||

            !validId(transactionId) ||

            !state.transactions.some(

                item => item.id === transactionId

            )

        ) {

            return;

        }

        const requestId = ++state.detailsRequest;

        const generation = state.generation;

        clearDetails();

        clearMessage("detailsMessage");

        show("detailsLoading");

        $("transactionDetailsDialog").showModal();

        try {

            const data = await requestJson(

                API.DETAILS + encodeURIComponent(transactionId)

            );

            if (

                requestId !== state.detailsRequest ||

                generation !== state.generation

            ) {

                return;

            }

            if (

                data.success !== true ||

                !validateTransaction(data.transaction) ||

                data.transaction.id !== transactionId

            ) {

                throw new Error("Invalid transaction details.");

            }

            state.selectedTransaction = data.transaction;

            renderTransactionDetails();

            show("transactionDetailsContent");

            disable("copyReferenceBtn", false);

        } catch {

            if (

                requestId === state.detailsRequest &&

                generation === state.generation &&

                !state.sessionExpired

            ) {

                showMessage(

                    "detailsMessage",

                    "Unable to retrieve transaction details.",

                    "error"

                );

            }

        } finally {

            if (requestId === state.detailsRequest) {

                show("detailsLoading", false);

            }

        }

    }

    function renderTransactionDetails() {

        const transaction = state.selectedTransaction;

        if (!transaction) return;

        const deposit =

            transaction.transactionType === "DEPOSIT";

        const icon = $("detailTransactionIcon");

        icon.className =

            `receipt-icon ${deposit ? "deposit" : "withdrawal"}`;

        icon.replaceChildren(createIcon(

            deposit

                ? "fa-solid fa-arrow-down"

                : "fa-solid fa-arrow-up"

        ));

        setText(

            "detailTransactionType",

            deposit ? "Deposit Money" : "Withdrawal Money"

        );

        setText(

            "detailAmount",

            formatTransactionAmount(transaction)

        );

        $("detailAmount").className =

            `financial-amount ${

                deposit ? "amount-positive" : "amount-negative"

            }`;

        setText("detailStatus", "Completed");

        $("detailStatus").className =

            "status-badge status-completed";

        setText(

            "detailReference",

            transaction.transactionReference

        );

        setText(

            "detailAccountType",

            accountTypeLabel(transaction.accountType)

        );

        setText(

            "detailAccountNumber",

            transaction.maskedAccountNumber

        );

        setText(

            "detailPreviousBalance",

            formatMoney(transaction.previousBalance)

        );

        setText(

            "detailUpdatedBalance",

            formatMoney(transaction.updatedBalance)

        );

        setText(

            "detailDate",

            formatDate(transaction.createdAt)

        );

        setText(

            "detailDescription",

            state.hideBalance

                ? "Hidden in privacy mode"

                : transaction.description || "No description"

        );

    }

    function clearDetails() {

        state.selectedTransaction = null;

        show("transactionDetailsContent", false);

        disable("copyReferenceBtn");

        [

            "detailTransactionType",

            "detailAmount",

            "detailStatus",

            "detailReference",

            "detailAccountType",

            "detailAccountNumber",

            "detailPreviousBalance",

            "detailUpdatedBalance",

            "detailDate",

            "detailDescription"

        ].forEach(id => setText(id, "—"));

    }

    function closeDetails() {

        state.detailsRequest++;

        clearDetails();

        show("detailsLoading", false);

        clearMessage("detailsMessage");

        if ($("transactionDetailsDialog").open) {

            $("transactionDetailsDialog").close();

        }

    }

    /* ======================================
       22. COPY TRANSACTION REFERENCE
    ====================================== */

    async function copyReference() {

        if (

            !state.selectedTransaction ||

            state.sessionExpired ||

            state.loggingOut

        ) {

            return;

        }

        const reference =

            state.selectedTransaction.transactionReference;

        if (!referencePattern.test(reference)) return;

        try {

            await navigator.clipboard.writeText(reference);

            showMessage(

                "detailsMessage",

                "Transaction reference copied successfully.",

                "success"

            );

        } catch {

            showMessage(

                "detailsMessage",

                "Unable to copy the reference automatically.",

                "warning"

            );

        }

    }

    /* ======================================
       23. FINANCIAL PRIVACY MODE
    ====================================== */

    function togglePrivacy() {

        if (isBusy()) return;

        state.hideBalance = !state.hideBalance;

        const button = $("toggleBalanceBtn");

        button.setAttribute(

            "aria-pressed",

            String(state.hideBalance)

        );

        button.setAttribute(

            "aria-label",

            state.hideBalance

                ? "Show financial amounts"

                : "Hide financial amounts"

        );

        button.replaceChildren(createIcon(

            state.hideBalance

                ? "fa-solid fa-eye-slash"

                : "fa-solid fa-eye"

        ));

        renderSummary();

        if (state.summary) {

            renderTransactions();

        }

        renderTransactionDetails();

    }

    /* ======================================
       24. CONTROL MANAGEMENT
    ====================================== */

    function updateControls() {

        const busy = isBusy();

        disable("filterFields", busy);

        disable("pageSize", busy);

        disable("refreshTransactionsBtn", busy);

        disable("toggleBalanceBtn", busy);

        disable("logoutBtn", busy);

        disable("clearEmptyFiltersBtn", busy);

        document.querySelectorAll(".view-details-btn")

            .forEach(button => {

                button.disabled = busy;

            });

        renderPagination();

        // Statement APIs are not implemented yet.

        [

            "openStatementBtn",

            "viewStatementBtn",

            "downloadStatementBtn",

            "emailStatementBtn",

            "statementFields",

            "generateStatementBtn",

            "previewDownloadBtn",

            "previewEmailBtn"

        ].forEach(id => disable(id));

    }

    /* ======================================
       25. CLEAR TRANSACTION DATA
    ====================================== */

    function clearHistory() {

        state.transactions = [];

        state.summary = null;

        state.totalPages = 0;

        state.totalElements = 0;

        $("transactionsBody").replaceChildren();

        $("activeFilters").replaceChildren();

        show("activeFilters", false);

        show("emptyState", false);

        show("pagination", false);

        show("transactionTableWrapper", false);

        setText(

            "transactionResultCount",

            "Loading transaction records..."

        );

        renderSummary();

    }

    function clearSensitiveData() {

        state.user = null;

        state.accounts = [];

        state.filters = {};

        state.page = 0;

        clearHistory();

        closeDetails();

        $("accountFilter").replaceChildren(

            new Option("All Accounts", "")

        );

        $("statementAccount").replaceChildren(

            new Option("Choose Account", "")

        );

        $("transactionFilterForm").reset();

        $("toastContainer").replaceChildren();

        $("statementPreviewBody").replaceChildren();

        setText("profileName", "Customer");

        setText("profileAvatar", "U");

        setText("profileRole", "Personal Banking");

        show("adminNavBtn", false);

        show("transactionsApp", false);

    }

    /* ======================================
       26. REFRESH TRANSACTION HISTORY
    ====================================== */

    async function refreshHistory() {

        if (isBusy()) return;

        state.refreshing = true;

        const generation = state.generation;

        clearMessage("pageMessage");

        updateControls();

        try {

            await loadHistory();

        } catch {

            if (

                generation === state.generation &&

                !state.sessionExpired

            ) {

                clearHistory();

                setText(

                    "transactionResultCount",

                    "Transaction history unavailable"

                );

                showMessage(

                    "pageMessage",

                    "Unable to load transaction history. Please refresh and try again.",

                    "error"

                );

            }

        } finally {

            if (generation === state.generation) {

                state.refreshing = false;

                updateControls();

            }

        }

    }

    /* ======================================
       27. REFRESH COMPLETE PAGE DATA
    ====================================== */

    async function refreshAll() {

        if (

            isBusy() ||

            $("transactionDetailsDialog").open ||

            $("logoutDialog").open

        ) {

            return;

        }

        state.refreshing = true;

        const generation = state.generation;

        clearMessage("pageMessage");

        clearHistory();

        updateControls();

        try {

            await loadProfile();

            await loadAccounts();

            if (

                state.filters.accountId &&

                !state.accounts.some(

                    account =>

                        account.id === state.filters.accountId

                )

            ) {

                throw new Error("Selected account unavailable.");

            }

            await loadHistory();

            toast("Transaction history refreshed.", "success");

        } catch {

            if (

                generation === state.generation &&

                !state.sessionExpired

            ) {

                clearSensitiveData();

                show("pageLoader");

                setText(

                    "loaderMessage",

                    "Unable to refresh your banking information."

                );

                show("retryLoadBtn");

            }

        } finally {

            if (generation === state.generation) {

                state.refreshing = false;

                updateControls();

            }

        }

    }

    /* ======================================
       28. MOBILE SIDEBAR
    ====================================== */

    function openSidebar() {

        $("sidebar").classList.add("open");

        document.body.classList.add("sidebar-open");

        show("sidebarOverlay");

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            "true"

        );

    }

    function closeSidebar() {

        $("sidebar").classList.remove("open", "active");

        document.body.classList.remove("sidebar-open");

        show("sidebarOverlay", false);

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            "false"

        );

    }

    /* ======================================
       29. SESSION EXPIRATION
    ====================================== */

    function expireSession() {

        if (state.sessionExpired) return;

        state.sessionExpired = true;

        cancelRequests();

        clearSensitiveData();

        closeSidebar();

        show("pageLoader", false);

        document.querySelectorAll("dialog[open]")

            .forEach(dialog => dialog.close());

        $("sessionExpiredDialog").showModal();

    }

    /* ======================================
       30. SECURE LOGOUT
    ====================================== */

    function openLogoutDialog() {

        if (isBusy()) return;

        clearMessage("logoutMessage");

        closeSidebar();

        $("logoutDialog").showModal();

    }

    async function logout() {

        if (

            state.loggingOut ||

            state.sessionExpired

        ) {

            return;

        }

        state.loggingOut = true;

        cancelRequests();

        clearSensitiveData();

        disable("confirmLogoutBtn");

        disable("cancelLogoutBtn");

        clearMessage("logoutMessage");

        try {

            await securePost(API.LOGOUT);

            window.location.replace("/login.html");

        } catch {

            if (!state.sessionExpired) {

                showMessage(

                    "logoutMessage",

                    "Logout could not be confirmed. Please retry.",

                    "error"

                );

                disable("confirmLogoutBtn", false);

            }

        } finally {

            state.loggingOut = false;

            if (!state.sessionExpired) {

                disable("cancelLogoutBtn", false);

            }

        }

    }

    /* ======================================
       31. INITIALIZE APPLICATION
    ====================================== */

    async function initialize() {

        if (

            state.loading ||

            state.refreshing ||

            state.loggingOut ||

            state.sessionExpired

        ) {

            return;

        }

        state.loading = true;

        const generation = state.generation;

        show("transactionsApp", false);

        show("pageLoader");

        show("retryLoadBtn", false);

        setText(

            "loaderMessage",

            "Loading your transaction history..."

        );

        updateControls();

        try {

            state.page = 0;

            state.filters = {};

            await loadProfile();

            await loadAccounts();

            readRequestedAccount();

            await loadHistory();

            show("pageLoader", false);

            show("transactionsApp");

        } catch {

            if (

                generation === state.generation &&

                !state.sessionExpired

            ) {

                clearSensitiveData();

                setText(

                    "loaderMessage",

                    "Unable to load transaction history. Check your connection or account selection."

                );

                show("retryLoadBtn");

            }

        } finally {

            if (generation === state.generation) {

                state.loading = false;

                updateControls();

            }

        }

    }

    /* ======================================
       32. EVENT LISTENERS
    ====================================== */

    $("transactionFilterForm")

        .addEventListener("submit", applyFilters);

    $("resetFiltersBtn")

        .addEventListener("click", resetFilters);

    $("clearEmptyFiltersBtn")

        .addEventListener("click", resetFilters);

    $("datePreset")

        .addEventListener("change", updateCustomDates);

    $("pageSize").addEventListener("change", async () => {

        if (isBusy()) return;

        const size = Number($("pageSize").value);

        if (![10, 20, 50, 100].includes(size)) return;

        state.size = size;

        state.page = 0;

        await refreshHistory();

    });

    $("firstPageBtn").addEventListener("click", () => {

        changePage(0);

    });

    $("previousPageBtn").addEventListener("click", () => {

        changePage(state.page - 1);

    });

    $("nextPageBtn").addEventListener("click", () => {

        changePage(state.page + 1);

    });

    $("lastPageBtn").addEventListener("click", () => {

        changePage(state.totalPages - 1);

    });

    $("refreshTransactionsBtn")

        .addEventListener("click", refreshAll);

    $("toggleBalanceBtn")

        .addEventListener("click", togglePrivacy);

    $("closeDetailsBtn")

        .addEventListener("click", closeDetails);

    $("doneDetailsBtn")

        .addEventListener("click", closeDetails);

    $("copyReferenceBtn")

        .addEventListener("click", copyReference);

    $("transactionDetailsDialog")

        .addEventListener("cancel", event => {

            event.preventDefault();

            closeDetails();

        });

    $("menuToggleBtn").addEventListener("click", () => {

        if ($("sidebar").classList.contains("open")) {

            closeSidebar();

        } else {

            openSidebar();

        }

    });

    $("sidebarOverlay")

        .addEventListener("click", closeSidebar);

    $("logoutBtn")

        .addEventListener("click", openLogoutDialog);

    $("confirmLogoutBtn")

        .addEventListener("click", logout);

    $("cancelLogoutBtn").addEventListener("click", () => {

        if (state.loggingOut) return;

        $("logoutDialog").close();

        if (!state.user) {

            initialize();

        }

    });

    $("logoutDialog")

        .addEventListener("cancel", event => {

            event.preventDefault();

            if (!state.loggingOut) {

                $("logoutDialog").close();

                if (!state.user) initialize();

            }

        });

    $("sessionExpiredDialog")

        .addEventListener("cancel", event => {

            event.preventDefault();

        });

    $("retryLoadBtn")

        .addEventListener("click", initialize);

    // Prevent accidental statement submission
    // before the backend is implemented.

    $("statementForm").addEventListener("submit", event => {

        event.preventDefault();

    });

    /* ======================================
       33. PAGE LIFECYCLE SECURITY
    ====================================== */

    document.addEventListener("visibilitychange", () => {

        if (

            document.visibilityState === "visible" &&

            state.user &&

            !isBusy()

        ) {

            refreshAll();

        }

    });

    window.addEventListener("online", () => {

        if (state.user && !isBusy()) {

            refreshAll();

        }

    });

    window.addEventListener("pagehide", () => {

        cancelRequests();

        clearSensitiveData();

    });

    window.addEventListener("pageshow", event => {

        if (event.persisted) {

            window.location.reload();

        }

    });

    window.addEventListener("resize", () => {

        if (window.innerWidth > 900) {

            closeSidebar();

        }

    });

    document.addEventListener("keydown", event => {

        if (event.key === "Escape") {

            closeSidebar();

        }

    });

    /* ======================================
       34. START APPLICATION
    ====================================== */

    updateCustomDates();

    initialize();

});

/* ==========================================
   END OF NEXA BANK TRANSACTIONS JAVASCRIPT
========================================== */
