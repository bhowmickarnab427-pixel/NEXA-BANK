"use strict";

document.addEventListener("DOMContentLoaded", () => {

    /* ==========================================
       NEXA BANK
       TRANSACTION AND STATEMENT MANAGEMENT
    ========================================== */

    const API = {
        PROFILE: "/api/user/me",
        ACCOUNTS: "/api/accounts",
        HISTORY: "/api/transactions/history",
        DETAILS: "/api/transactions/",
        CSRF: "/api/auth/csrf",
        LOGOUT: "/api/auth/logout",
        PREVIEW: "/api/transactions/statement/preview",
        DOWNLOAD: "/api/transactions/statement/download",
        PROTECTED: "/api/transactions/statement/protected-download",
        OTP_REQUEST: "/api/transactions/statement/security/request-otp",
        OTP_RESEND: "/api/transactions/statement/security/resend-otp",
        OTP_VERIFY: "/api/transactions/statement/security/verify-otp",
        OTP_CANCEL: "/api/transactions/statement/security/cancel"
    };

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
        statementBusy: false,
        loggingOut: false,
        sessionExpired: false,
        hideBalance: false,
        statement: null,
        statementRequest: null,
        challengeId: null,
        otpExpiresAt: 0,
        resendAt: 0,
        otpInterval: null,
        deliveryReference: null,
        generation: 0
    };

    const $ = id => document.getElementById(id);

    const statementDialogs = [
        "statementDialog",
        "statementPreviewDialog",
        "statementPasswordDialog",
        "statementOtpDialog",
        "statementDeliveryDialog"
    ];

    const controllers = new Set();

    /* ==========================================
       1. COMMON UTILITIES
    ========================================== */

    function setText(id, value) {
        const element = $(id);
        if (element) {
            element.textContent = value ?? "—";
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

    function on(id, event, handler) {
        $(id)?.addEventListener(event, handler);
    }

    function element(tag, text = "", className = "") {
        const node = document.createElement(tag);
        node.textContent = text;
        node.className = className;
        return node;
    }

    function icon(className) {
        return element("i", "", className);
    }

    function showMessage(id, message, type = "error") {
        const node = $(id);
        if (!node) return;

        node.className = `message ${type}`;
        node.textContent = message;
        node.hidden = false;
    }

    function clearMessage(id) {
        setText(id, "");
        show(id, false);
    }

    function toast(message, type = "success") {
        const node = element("div", message, `toast ${type}`);

        $("toastContainer").appendChild(node);

        setTimeout(() => node.remove(), 4500);
    }

    function openDialog(id) {
        const dialog = $(id);

        if (dialog && !dialog.open) {
            dialog.showModal();
        }
    }

    function closeDialog(id) {
        const dialog = $(id);

        if (dialog?.open) {
            dialog.close();
        }
    }

    function validId(value) {
        return Number.isSafeInteger(Number(value))
            && Number(value) > 0;
    }

    function busy() {
        return state.loading
            || state.statementBusy
            || state.loggingOut
            || state.sessionExpired;
    }

    function statementOpen() {
        return statementDialogs.some(id => $(id)?.open);
    }

    function cancelRequests() {
        state.generation++;

        controllers.forEach(controller => controller.abort());
        controllers.clear();
    }

    /* ==========================================
       2. FINANCIAL UTILITIES
    ========================================== */

    function toPaise(value) {
        if (typeof value === "number") {
            if (!Number.isFinite(value)
                || Math.abs(value) >= 2 ** 46) {
                throw new Error("Invalid financial amount.");
            }
        }

        const text = String(value);

        if (!/^-?\d{1,19}(\.\d{1,2})?$/.test(text)) {
            throw new Error("Invalid financial amount.");
        }

        const negative = text.startsWith("-");
        const parts = text.replace(/^-/, "").split(".");

        const amount =
            BigInt(parts[0]) * 100n
            + BigInt((parts[1] || "").padEnd(2, "0"));

        return negative ? -amount : amount;
    }

    function formatMoney(value) {
        if (state.hideBalance) {
            return "₹ ••••••";
        }

        try {
            const paise = toPaise(value);
            const negative = paise < 0n;
            const absolute = negative ? -paise : paise;

            const rupees = absolute / 100n;
            const fraction = String(absolute % 100n)
                .padStart(2, "0");

            return `${negative ? "-" : ""}₹${rupees.toLocaleString("en-IN")}.${fraction}`;

        } catch {
            return "—";
        }
    }

    function transactionAmount(transaction) {
        if (state.hideBalance) {
            return "₹ ••••••";
        }

        return (
            transaction.transactionType === "DEPOSIT"
                ? "+"
                : "-"
        ) + formatMoney(transaction.amount);
    }

    function formatDate(value) {
        if (!value) return "—";

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {
            return "—";
        }

        return date.toLocaleString("en-IN", {
            day: "2-digit",
            month: "short",
            year: "numeric",
            hour: "2-digit",
            minute: "2-digit"
        });
    }

    function dateString(date) {
        const year = date.getFullYear();
        const month = String(date.getMonth() + 1)
            .padStart(2, "0");
        const day = String(date.getDate())
            .padStart(2, "0");

        return `${year}-${month}-${day}`;
    }

    function parseDate(value) {
        if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {
            throw new Error("Select a valid date.");
        }

        const date = new Date(`${value}T00:00:00`);

        if (Number.isNaN(date.getTime())
            || dateString(date) !== value) {
            throw new Error("Invalid date.");
        }

        return date;
    }

    function addDays(date, days) {
        const result = new Date(date);
        result.setDate(result.getDate() + days);
        return result;
    }

    function dateRange(preset, startValue, endValue) {
        const today = parseDate(dateString(new Date()));

        let start;
        let end;

        if (preset === "all") return {};

        if (preset === "custom") {
            start = parseDate(startValue);
            end = parseDate(endValue);

            if (start > end || end > today) {
                throw new Error("Select a valid date range.");
            }
        } else {
            const days = {
                today: 1,
                "7d": 7,
                "30d": 30,
                "90d": 90,
                "365d": 365
            }[preset];

            if (!days) {
                throw new Error("Invalid period.");
            }

            start = addDays(today, -(days - 1));
            end = today;
        }

        return {
            startDate: `${dateString(start)}T00:00:00`,
            endDate: `${dateString(addDays(end, 1))}T00:00:00`
        };
    }

    function periodLabel(request) {
        const start = new Date(request.startDate);
        const end = new Date(request.endDate);

        end.setDate(end.getDate() - 1);

        return `${start.toLocaleDateString("en-IN")} – ${end.toLocaleDateString("en-IN")}`;
    }

    function queryString(params) {
        const query = new URLSearchParams();

        Object.entries(params).forEach(([key, value]) => {
            if (value !== undefined
                && value !== null
                && value !== "") {
                query.set(key, String(value));
            }
        });

        return query.toString();
    }

    /* ==========================================
       3. SECURE API REQUESTS
    ========================================== */

    async function request(url, options = {}, pdf = false) {
        const controller = new AbortController();
        const generation = state.generation;

        controllers.add(controller);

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

            if (generation !== state.generation) {
                throw new Error("Request cancelled.");
            }

            if (response.status === 401) {
                expireSession();
                throw new Error("Your session has expired.");
            }

            const contentType =
                response.headers.get("Content-Type") || "";

            if (pdf && response.ok) {
                if (!contentType.includes("application/pdf")) {
                    throw new Error("Invalid PDF response.");
                }

                const blob = await response.blob();

                if (generation !== state.generation) {
                    throw new Error("Request cancelled.");
                }

                if (blob.size < 5 || blob.size > 15728640) {
                    throw new Error("Invalid PDF file size.");
                }

                const signature = await blob.slice(0, 5).text();

                if (signature !== "%PDF-") {
                    throw new Error("Invalid PDF file.");
                }

                return { blob, response };
            }

            if (!contentType.includes("application/json")) {
                throw new Error(
                    response.status === 403
                        ? "Access denied. Please refresh."
                        : "Unexpected server response."
                );
            }

            const data = await response.json();

            if (generation !== state.generation) {
                throw new Error("Request cancelled.");
            }

            if (!response.ok || data.success === false) {
                const error = new Error(
                    typeof data.message === "string"
                        ? data.message.slice(0, 500)
                        : "Unable to complete the request."
                );

                error.code = data.errorCode;
                error.status = response.status;
                error.data = data;

                throw error;
            }

            return data;

        } finally {
            clearTimeout(timeout);
            controllers.delete(controller);
        }
    }

    async function securePost(url, body, pdf = false) {
        const generation = state.generation;
        const csrf = await request(API.CSRF);

        if (generation !== state.generation) {
            throw new Error("Request cancelled.");
        }

        if (typeof csrf.token !== "string" || !csrf.token) {
            throw new Error("Security token unavailable.");
        }

        const headers = {
            "Accept": pdf
                ? "application/pdf, application/json"
                : "application/json",
            "X-CSRF-TOKEN": csrf.token
        };

        const options = {
            method: "POST",
            headers
        };

        if (body !== undefined) {
            headers["Content-Type"] = "application/json";
            options.body = JSON.stringify(body);
        }

        return request(url, options, pdf);
    }

    /* ==========================================
       4. CUSTOMER PROFILE
    ========================================== */

    async function loadProfile() {
        const data = await request(API.PROFILE);

        const user = data.user;

        if (!data.success
            || !data.authenticated
            || !user
            || user.accountStatus !== "ACTIVE"
            || user.emailVerified !== true
            || user.termsAccepted !== true
            || !["USER", "ADMIN"].includes(user.role)) {

            expireSession();
            throw new Error("Authentication required.");
        }

        state.user = user;

        setText("profileName", user.fullName || "Customer");

        setText(
            "profileAvatar",
            (user.fullName || "U").trim().charAt(0).toUpperCase()
        );

        setText(
            "profileRole",
            user.role === "ADMIN"
                ? "Administrator"
                : "Personal Banking"
        );

        show("adminNavBtn", user.role === "ADMIN");
        disable("adminNavBtn");
    }

    /* ==========================================
       5. BANK ACCOUNTS
    ========================================== */

    async function loadAccounts() {
        const data = await request(API.ACCOUNTS);

        if (!data.success
            || !Array.isArray(data.accounts)
            || data.accounts.length > 2) {
            throw new Error("Invalid account response.");
        }

        const ids = new Set();
        const types = new Set();

        state.accounts = data.accounts.map(account => {
            if (!validId(account.id)
                || ids.has(Number(account.id))
                || types.has(account.accountType)
                || !["SAVINGS", "CURRENT"].includes(account.accountType)
                || !/^XXXX XXXX \d{4}$/.test(account.maskedAccountNumber)
                || account.currency !== "INR") {

                throw new Error("Invalid account information.");
            }

            ids.add(Number(account.id));
            types.add(account.accountType);

            return {
                ...account,
                id: Number(account.id)
            };
        });

        populateAccounts();
    }

    function populateAccounts() {
        const accountFilter = $("accountFilter");
        const statementAccount = $("statementAccount");

        const previous = accountFilter.value;

        accountFilter.replaceChildren(
            new Option("All Accounts", "")
        );

        statementAccount.replaceChildren(
            new Option("Choose Account", "")
        );

        state.accounts.forEach(account => {
            const label =
                `${account.accountType} — ${account.maskedAccountNumber}`;

            accountFilter.add(
                new Option(label, String(account.id))
            );

            statementAccount.add(
                new Option(label, String(account.id))
            );
        });

        if (state.accounts.some(a => String(a.id) === previous)) {
            accountFilter.value = previous;
        }
    }

    function readRequestedAccount() {
        const params = new URLSearchParams(location.search);
        const values = params.getAll("accountId");

        if (values.length === 0) return;

        if (values.length !== 1
            || !/^[1-9]\d*$/.test(values[0])
            || !state.accounts.some(a => a.id === Number(values[0]))) {

            showMessage(
                "pageMessage",
                "Requested account unavailable. Showing all accounts.",
                "warning"
            );

            return;
        }

        state.filters.accountId = Number(values[0]);
        $("accountFilter").value = values[0];
    }

    /* ==========================================
       6. TRANSACTION VALIDATION
    ========================================== */

    function validateTransaction(transaction) {
        if (!transaction
            || !validId(transaction.id)
            || !validId(transaction.accountId)
            || !["DEPOSIT", "WITHDRAWAL"].includes(
                transaction.transactionType
            )
            || transaction.transactionStatus !== "COMPLETED"
            || transaction.currency !== "INR"
            || !/^NEXA-[A-F0-9]{32}$/.test(
                transaction.transactionReference
            )) {
            throw new Error("Invalid transaction record.");
        }

        const account = state.accounts.find(
            item => item.id === Number(transaction.accountId)
        );

        if (!account
            || account.maskedAccountNumber !== transaction.maskedAccountNumber
            || account.accountType !== transaction.accountType) {
            throw new Error("Invalid transaction account.");
        }

        const amount = toPaise(transaction.amount);
        const previous = toPaise(transaction.previousBalance);
        const updated = toPaise(transaction.updatedBalance);

        const expected =
            transaction.transactionType === "DEPOSIT"
                ? previous + amount
                : previous - amount;

        if (amount <= 0n
            || previous < 0n
            || updated < 0n
            || updated !== expected
            || Number.isNaN(new Date(transaction.createdAt).getTime())) {

            throw new Error("Transaction verification failed.");
        }

        return transaction;
    }

    function validateSummary(summary) {
        if (!summary || summary.currency !== "INR") {
            throw new Error("Invalid financial summary.");
        }

        const deposits = toPaise(summary.totalDeposits);
        const withdrawals = toPaise(summary.totalWithdrawals);
        const net = toPaise(summary.netCashFlow);

        if (deposits < 0n
            || withdrawals < 0n
            || deposits - withdrawals !== net) {
            throw new Error("Invalid financial totals.");
        }

        const counts = [
            summary.totalTransactions,
            summary.depositCount,
            summary.withdrawalCount
        ];

        if (counts.some(n => !Number.isSafeInteger(n) || n < 0)
            || summary.depositCount + summary.withdrawalCount
                !== summary.totalTransactions) {

            throw new Error("Invalid transaction totals.");
        }

        return summary;
    }

    /* ==========================================
       7. LOAD TRANSACTION HISTORY
    ========================================== */

    async function loadHistory() {
        show("historyLoading");
        show("emptyState", false);
        show("pagination", false);

        $("transactionTableWrapper")
            .setAttribute("aria-busy", "true");

        try {
            const query = queryString({
                ...state.filters,
                page: state.page,
                size: state.size
            });

            const data = await request(
                `${API.HISTORY}?${query}`
            );

            if (!data.success
                || !Array.isArray(data.transactions)
                || data.page !== state.page
                || data.size !== state.size
                || !Number.isSafeInteger(data.totalPages)
                || !Number.isSafeInteger(data.totalElements)
                || data.totalPages < 0
                || data.totalElements < 0
                || data.transactions.length > state.size) {

                throw new Error("Invalid history response.");
            }

            if (data.totalPages > 0
                && state.page >= data.totalPages) {

                state.page = Math.min(data.totalPages - 1, 10000);

                return await loadHistory();
            }

            const ids = new Set();

            state.transactions = data.transactions.map(item => {
                const transaction = validateTransaction(item);

                if (ids.has(String(transaction.id))) {
                    throw new Error("Duplicate transaction record.");
                }

                ids.add(String(transaction.id));

                if (state.filters.accountId
                    && Number(transaction.accountId)
                        !== Number(state.filters.accountId)) {
                    throw new Error("Invalid account filter response.");
                }

                if (state.filters.type
                    && transaction.transactionType !== state.filters.type) {
                    throw new Error("Invalid type filter response.");
                }

                if (state.filters.reference
                    && transaction.transactionReference !== state.filters.reference) {
                    throw new Error("Invalid reference filter response.");
                }

                return transaction;
            });

            state.summary = validateSummary(data.summary);
            state.totalPages = data.totalPages;
            state.totalElements = data.totalElements;

            if (state.summary.totalTransactions !== state.totalElements
                || Math.ceil(state.totalElements / state.size)
                    !== state.totalPages) {
                throw new Error("History totals do not match.");
            }

            renderSummary();
            renderTransactions();
            renderPagination();
            renderActiveFilters();

        } finally {
            show("historyLoading", false);

            $("transactionTableWrapper")
                .setAttribute("aria-busy", "false");
        }
    }

    /* ==========================================
       8. FINANCIAL SUMMARY
    ========================================== */

    function renderSummary() {
        const summary = state.summary;

        setText(
            "totalDeposits",
            summary ? formatMoney(summary.totalDeposits) : "—"
        );

        setText(
            "totalWithdrawals",
            summary ? formatMoney(summary.totalWithdrawals) : "—"
        );

        setText(
            "netCashFlow",
            summary ? formatMoney(summary.netCashFlow) : "—"
        );

        setText("totalTransactions", summary?.totalTransactions);
        setText("depositCount", summary?.depositCount);
        setText("withdrawalCount", summary?.withdrawalCount);

        setText(
            "summaryPeriod",
            state.filters.startDate
                ? periodLabel(state.filters)
                : "All Time"
        );
    }

    /* ==========================================
       9. TRANSACTION TABLE
    ========================================== */

    function renderTransactions() {
        const body = $("transactionsBody");

        body.replaceChildren();

        const fragment = document.createDocumentFragment();

        state.transactions.forEach(transaction => {
            const deposit =
                transaction.transactionType === "DEPOSIT";

            const row = element("tr");

            const transactionCell = element("td");
            const info = element("div", "", "transaction-info");

            const transactionIcon = element(
                "div",
                "",
                `transaction-icon ${deposit ? "deposit" : "withdrawal"}`
            );

            transactionIcon.appendChild(
                icon(
                    deposit
                        ? "fa-solid fa-arrow-down"
                        : "fa-solid fa-arrow-up"
                )
            );

            const text = element("div");

            text.append(
                element("strong", deposit ? "Deposit" : "Withdrawal"),
                element(
                    "small",
                    state.hideBalance
                        ? "••••••"
                        : transaction.description || ""
                )
            );

            info.append(transactionIcon, text);
            transactionCell.appendChild(info);

            const accountCell = element("td");

            accountCell.append(
                element("strong", transaction.accountType),
                element("div", transaction.maskedAccountNumber)
            );

            const referenceCell = element(
                "td",
                transaction.transactionReference,
                "transaction-reference"
            );

            const amountCell = element(
                "td",
                transactionAmount(transaction),
                `transaction-amount financial-amount ${
                    deposit ? "amount-positive" : "amount-negative"
                }`
            );

            const statusCell = element("td");

            statusCell.appendChild(
                element(
                    "span",
                    "Completed",
                    "status-badge status-completed"
                )
            );

            const actionCell = element("td");

            const button = element(
                "button",
                "",
                "view-details-btn"
            );

            button.type = "button";
            button.title = "View transaction details";
            button.setAttribute(
                "aria-label",
                "View transaction details"
            );

            button.appendChild(icon("fa-solid fa-eye"));

            button.addEventListener(
                "click",
                () => openDetails(transaction.id)
            );

            actionCell.appendChild(button);

            row.append(
                transactionCell,
                accountCell,
                referenceCell,
                element("td", formatDate(transaction.createdAt)),
                amountCell,
                statusCell,
                actionCell
            );

            fragment.appendChild(row);
        });

        body.appendChild(fragment);

        const hasRecords = state.transactions.length > 0;

        show("emptyState", !hasRecords);
        show("transactionTableWrapper", hasRecords);

        setText(
            "transactionResultCount",
            `${state.totalElements.toLocaleString("en-IN")} transaction records`
        );
    }

    /* ==========================================
       10. PAGINATION
    ========================================== */

    function renderPagination() {
        const total = state.totalPages;

        show("pagination", total > 0);

        setText("currentPageNumber", state.page + 1);

        setText(
            "paginationInfo",
            `Page ${state.page + 1} of ${Math.max(total, 1)}`
        );

        disable("firstPageBtn", busy() || state.page === 0);
        disable("previousPageBtn", busy() || state.page === 0);

        disable(
            "nextPageBtn",
            busy()
                || state.page >= total - 1
                || state.page >= 10000
        );

        disable(
            "lastPageBtn",
            busy()
                || state.page >= total - 1
                || total - 1 > 10000
        );
    }

    async function changePage(page) {
        if (busy()
            || page < 0
            || page >= state.totalPages
            || page > 10000) return;

        state.page = page;

        await refreshHistory();
    }

    /* ==========================================
       11. SEARCH AND FILTERS
    ========================================== */

    function updateCustomDates() {
        const custom = $("datePreset").value === "custom";

        show("customDateFields", custom);
        disable("startDate", !custom);
        disable("endDate", !custom);

        const today = dateString(new Date());

        $("startDate").max = today;
        $("endDate").max = today;
    }

    async function applyFilters(event) {
        event.preventDefault();

        if (busy()) return;

        clearMessage("filterMessage");

        try {
            const reference =
                $("referenceSearch").value.trim().toUpperCase();

            const accountId = $("accountFilter").value;
            const type = $("typeFilter").value;

            if (reference
                && !/^NEXA-[A-F0-9]{32}$/.test(reference)) {
                throw new Error("Enter a valid full transaction reference.");
            }

            if (accountId
                && !state.accounts.some(a => a.id === Number(accountId))) {
                throw new Error("Invalid account.");
            }

            if (type && !["DEPOSIT", "WITHDRAWAL"].includes(type)) {
                throw new Error("Invalid transaction type.");
            }

            state.filters = {
                ...(reference ? { reference } : {}),
                ...(accountId ? { accountId: Number(accountId) } : {}),
                ...(type ? { type } : {}),
                ...dateRange(
                    $("datePreset").value,
                    $("startDate").value,
                    $("endDate").value
                )
            };

            state.page = 0;

            await refreshHistory();

        } catch (error) {
            showMessage("filterMessage", error.message);
        }
    }

    async function resetFilters() {
        if (busy()) return;

        $("transactionFilterForm").reset();

        state.filters = {};
        state.page = 0;

        clearMessage("filterMessage");

        updateCustomDates();

        await refreshHistory();
    }

    function renderActiveFilters() {
        const container = $("activeFilters");

        container.replaceChildren();

        const labels = [];

        if (state.filters.accountId) {
            const account = state.accounts.find(
                a => a.id === state.filters.accountId
            );

            labels.push(account?.accountType || "Account");
        }

        if (state.filters.type) {
            labels.push(state.filters.type);
        }

        if (state.filters.reference) {
            labels.push(state.filters.reference);
        }

        if (state.filters.startDate) {
            labels.push(periodLabel(state.filters));
        }

        labels.forEach(label => {
            container.appendChild(
                element("span", label, "filter-chip")
            );
        });

        show("activeFilters", labels.length > 0);
    }

    /* ==========================================
       12. TRANSACTION DETAILS
    ========================================== */

    let detailsRequest = 0;

    async function openDetails(id) {
        if (busy() || !validId(id)) return;

        const current = ++detailsRequest;

        state.selectedTransaction = null;

        clearMessage("detailsMessage");
        show("transactionDetailsContent", false);
        show("detailsLoading");
        disable("copyReferenceBtn");

        openDialog("transactionDetailsDialog");

        try {
            const data = await request(
                `${API.DETAILS}${encodeURIComponent(id)}`
            );

            if (current !== detailsRequest
                || !$("transactionDetailsDialog").open) return;

            const transaction = validateTransaction(data.transaction);

            if (!data.success
                || Number(transaction.id) !== Number(id)) {
                throw new Error("Invalid transaction details.");
            }

            state.selectedTransaction = transaction;

            renderTransactionDetails();

            show("transactionDetailsContent");
            disable("copyReferenceBtn", false);

        } catch (error) {
            if (current === detailsRequest && !state.sessionExpired) {
                showMessage("detailsMessage", error.message);
            }
        } finally {
            if (current === detailsRequest) {
                show("detailsLoading", false);
            }
        }
    }

    function renderTransactionDetails() {
        const transaction = state.selectedTransaction;

        if (!transaction) return;

        const deposit =
            transaction.transactionType === "DEPOSIT";

        $("detailTransactionIcon").className =
            `receipt-icon ${deposit ? "deposit" : "withdrawal"}`;

        $("detailTransactionIcon").replaceChildren(
            icon(
                deposit
                    ? "fa-solid fa-arrow-down"
                    : "fa-solid fa-arrow-up"
            )
        );

        setText(
            "detailTransactionType",
            deposit ? "Money Deposit" : "Money Withdrawal"
        );

        setText("detailAmount", transactionAmount(transaction));
        setText("detailStatus", "Completed");

        $("detailStatus").className =
            "status-badge status-completed";

        setText("detailReference", transaction.transactionReference);
        setText("detailAccountType", transaction.accountType);
        setText("detailAccountNumber", transaction.maskedAccountNumber);

        setText(
            "detailPreviousBalance",
            formatMoney(transaction.previousBalance)
        );

        setText(
            "detailUpdatedBalance",
            formatMoney(transaction.updatedBalance)
        );

        setText("detailDate", formatDate(transaction.createdAt));

        setText(
            "detailDescription",
            state.hideBalance
                ? "••••••"
                : transaction.description || "—"
        );
    }

    function closeDetails() {
        detailsRequest++;

        state.selectedTransaction = null;

        closeDialog("transactionDetailsDialog");
        show("transactionDetailsContent", false);
        show("detailsLoading", false);
        disable("copyReferenceBtn");

        [
            "detailAmount",
            "detailReference",
            "detailAccountType",
            "detailAccountNumber",
            "detailPreviousBalance",
            "detailUpdatedBalance",
            "detailDate",
            "detailDescription"
        ].forEach(id => setText(id, "—"));
    }

    async function copyText(value) {
        if (!value) return;

        try {
            await navigator.clipboard.writeText(value);
            toast("Reference copied successfully.");

        } catch {
            toast("Unable to copy reference.", "error");
        }
    }

    /* ==========================================
       13. FINANCIAL PRIVACY
    ========================================== */

    function togglePrivacy() {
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

        button.replaceChildren(
            icon(
                state.hideBalance
                    ? "fa-solid fa-eye-slash"
                    : "fa-solid fa-eye"
            )
        );

        renderSummary();

        if (state.summary) renderTransactions();

        renderTransactionDetails();

        if (state.statement) renderStatementPreview();
    }

    /* ==========================================
       14. STATEMENT CONTROL MANAGEMENT
    ========================================== */

    function updateControls() {
        const locked = busy();

        [
            "filterFields",
            "pageSize",
            "refreshTransactionsBtn",
            "toggleBalanceBtn",
            "logoutBtn",
            "clearEmptyFiltersBtn"
        ].forEach(id => disable(id, locked));

        document.querySelectorAll(".view-details-btn")
            .forEach(button => {
                button.disabled = locked;
            });

        const statementDisabled =
            locked || !state.user || state.accounts.length === 0;

        [
            "openStatementBtn",
            "viewStatementBtn",
            "downloadStatementBtn",
            "emailStatementBtn"
        ].forEach(id => disable(id, statementDisabled));

        disable("statementFields", statementDisabled);
        disable("generateStatementBtn", statementDisabled);

        disable("statementPasswordFields", locked);
        disable("statementOtpFields", locked);

        [
            "previewDownloadBtn",
            "previewProtectedDownloadBtn",
            "previewEmailBtn"
        ].forEach(id => {
            disable(id, locked || !state.statement);
        });

        [
            "closeStatementBtn",
            "cancelStatementBtn",
            "closeStatementPreviewBtn",
            "closePasswordDialogBtn",
            "cancelPasswordDownloadBtn",
            "closeStatementOtpBtn",
            "cancelStatementOtpBtn"
        ].forEach(id => disable(id, state.statementBusy));

        renderPagination();
        updatePasswordValidation();
        updateOtpTimer();
    }

    function setStatementBusy(value, loader, textId, message) {
        state.statementBusy = value;

        if (loader) show(loader, value);

        if (textId && message) {
            setText(textId, message);
        }

        updateControls();
    }

    /* ==========================================
       15. STATEMENT REQUEST DIALOG
    ========================================== */

    function openStatement(action = "view") {
        if (busy() || !state.accounts.length) return;

        clearStatementData();

        $("statementForm").reset();

        const selected = state.filters.accountId
            || (state.accounts.length === 1
                ? state.accounts[0].id
                : "");

        $("statementAccount").value = String(selected);
        $("statementPeriod").value = "30d";
        $("statementAction").value = action;

        clearMessage("statementMessage");

        updateStatementOptions();
        updateControls();

        openDialog("statementDialog");
    }

    function updateStatementOptions() {
        const custom =
            $("statementPeriod").value === "custom";

        show("statementCustomDates", custom);
        disable("statementStartDate", !custom);
        disable("statementEndDate", !custom);

        $("statementStartDate").required = custom;
        $("statementEndDate").required = custom;

        const today = dateString(new Date());

        $("statementStartDate").max = today;
        $("statementEndDate").max = today;

        const action = $("statementAction").value;

        show("statementDownloadNotice", action === "download");

        show(
            "statementProtectedNotice",
            action === "protected-download"
        );

        show("statementEmailNotice", action === "email");
    }

    function getStatementRequest() {
        const accountId = Number($("statementAccount").value);

        if (!validId(accountId)
            || !state.accounts.some(a => a.id === accountId)) {
            throw new Error("Please select your bank account.");
        }

        const range = dateRange(
            $("statementPeriod").value,
            $("statementStartDate").value,
            $("statementEndDate").value
        );

        const startDay = Date.parse(
            range.startDate.slice(0, 10) + "T00:00:00Z"
        );

        const endDay = Date.parse(
            range.endDate.slice(0, 10) + "T00:00:00Z"
        );

        if (endDay <= startDay
            || endDay - startDay > 366 * 86400000) {
            throw new Error("Maximum statement period is 366 days.");
        }

        return { accountId, ...range };
    }

    async function submitStatement(event) {
        event.preventDefault();

        if (busy()) return;

        clearMessage("statementMessage");

        try {
            state.statementRequest = getStatementRequest();

            const action = $("statementAction").value;

            switch (action) {
                case "view":
                    await loadStatementPreview();
                    break;

                case "download":
                    await downloadStatement(false);
                    break;

                case "protected-download":
                    openPasswordDialog();
                    break;

                case "email":
                    await requestStatementOtp();
                    break;

                default:
                    throw new Error("Invalid statement action.");
            }

        } catch (error) {
            if (!state.sessionExpired) {
                showMessage("statementMessage", error.message);
            }
        }
    }

    /* ==========================================
       16. STATEMENT DATA VALIDATION
    ========================================== */

    function validateStatement(data) {
        const selected = state.statementRequest;

        if (!data
            || !selected
            || Number(data.accountId) !== selected.accountId
            || data.currency !== "INR"
            || !/^NEXA-STMT-[A-F0-9]{32}$/.test(data.statementReference)
            || !Array.isArray(data.transactions)
            || data.transactions.length > 5000
            || data.transactions.length !== data.totalTransactions) {

            throw new Error("Invalid bank statement response.");
        }

        const account = state.accounts.find(
            a => a.id === selected.accountId
        );

        if (!account
            || data.maskedAccountNumber !== account.maskedAccountNumber
            || data.accountType !== account.accountType
            || new Date(data.startDate).getTime()
                !== new Date(selected.startDate).getTime()
            || new Date(data.endDate).getTime()
                !== new Date(selected.endDate).getTime()) {

            throw new Error("Statement account or period mismatch.");
        }

        const opening = toPaise(data.openingBalance);
        const credits = toPaise(data.totalCredits);
        const debits = toPaise(data.totalDebits);
        const closing = toPaise(data.closingBalance);

        if (opening < 0n
            || credits < 0n
            || debits < 0n
            || closing < 0n
            || opening + credits - debits !== closing) {

            throw new Error("Statement balance verification failed.");
        }

        let running = opening;
        let totalCredits = 0n;
        let totalDebits = 0n;
        let creditCount = 0;
        let debitCount = 0;

        const references = new Set();

        let previousTime = new Date(selected.startDate).getTime();

        data.transactions.forEach(transaction => {
            const credit = toPaise(transaction.credit);
            const debit = toPaise(transaction.debit);
            const previous = toPaise(transaction.previousBalance);
            const balance = toPaise(transaction.runningBalance);
            const time = new Date(transaction.createdAt).getTime();

            if (transaction.transactionStatus !== "COMPLETED"
                || !/^NEXA-[A-F0-9]{32}$/.test(
                    transaction.transactionReference
                )
                || references.has(transaction.transactionReference)
                || !Number.isFinite(time)
                || time < previousTime
                || time >= new Date(selected.endDate).getTime()
                || credit < 0n
                || debit < 0n
                || previous !== running
                || balance !== running + credit - debit
                || balance < 0n) {

                throw new Error("Statement transaction verification failed.");
            }

            if (transaction.transactionType === "DEPOSIT"
                && credit > 0n && debit === 0n) {

                creditCount++;

            } else if (transaction.transactionType === "WITHDRAWAL"
                && debit > 0n && credit === 0n) {

                debitCount++;

            } else {
                throw new Error("Invalid statement transaction type.");
            }

            references.add(transaction.transactionReference);

            previousTime = time;
            running = balance;
            totalCredits += credit;
            totalDebits += debit;
        });

        if (running !== closing
            || totalCredits !== credits
            || totalDebits !== debits
            || creditCount !== data.creditCount
            || debitCount !== data.debitCount) {

            throw new Error("Statement totals do not match.");
        }

        return data;
    }

    /* ==========================================
       17. BANK STATEMENT PREVIEW
    ========================================== */

    async function loadStatementPreview() {
        const generation = state.generation;

        setStatementBusy(
            true,
            "statementLoading",
            "statementLoadingText",
            "Preparing your bank statement..."
        );

        try {
            const data = await request(
                `${API.PREVIEW}?${queryString(state.statementRequest)}`
            );

            if (!data.success) {
                throw new Error("Statement preview unavailable.");
            }

            state.statement = validateStatement(data.statement);

            renderStatementPreview();

            closeDialog("statementDialog");

            clearMessage("statementPreviewMessage");
            show("statementPreviewContent");

            openDialog("statementPreviewDialog");

        } finally {
            if (generation === state.generation) {
                setStatementBusy(false, "statementLoading");
            }
        }
    }

    function renderStatementPreview() {
        const statement = state.statement;

        if (!statement) return;

        setText("previewStatementReference", statement.statementReference);
        setText("previewCustomerName", statement.customerName);
        setText("previewAccountNumber", statement.maskedAccountNumber);
        setText("previewAccountType", statement.accountType);

        setText(
            "previewStatementPeriod",
            periodLabel(state.statementRequest)
        );

        setText(
            "previewOpeningBalance",
            formatMoney(statement.openingBalance)
        );

        setText(
            "previewTotalCredits",
            formatMoney(statement.totalCredits)
        );

        setText(
            "previewTotalDebits",
            formatMoney(statement.totalDebits)
        );

        setText(
            "previewClosingBalance",
            formatMoney(statement.closingBalance)
        );

        setText(
            "previewGeneratedAt",
            `Generated at: ${formatDate(statement.generatedAt)}`
        );

        const body = $("statementPreviewBody");

        body.replaceChildren();

        const fragment = document.createDocumentFragment();

        statement.transactions.forEach(transaction => {
            const row = element("tr");

            row.append(
                element("td", formatDate(transaction.createdAt)),
                element(
                    "td",
                    state.hideBalance
                        ? "••••••"
                        : transaction.description || "—"
                ),
                element("td", transaction.transactionReference),
                element(
                    "td",
                    formatMoney(transaction.credit),
                    "amount-positive financial-amount"
                ),
                element(
                    "td",
                    formatMoney(transaction.debit),
                    "amount-negative financial-amount"
                ),
                element(
                    "td",
                    formatMoney(transaction.runningBalance),
                    "financial-amount"
                )
            );

            fragment.appendChild(row);
        });

        if (!statement.transactions.length) {
            const row = element("tr");

            const cell = element(
                "td",
                "No transactions during this statement period.",
                "table-placeholder"
            );

            cell.colSpan = 6;

            row.appendChild(cell);
            fragment.appendChild(row);
        }

        body.appendChild(fragment);
    }

    /* ==========================================
       18. PDF DOWNLOAD
    ========================================== */

    function savePdf(result, protectedPdf) {
        const header = result.response.headers.get(
            "X-Password-Protected"
        );

        if (header !== String(protectedPdf)) {
            throw new Error("PDF protection status could not be verified.");
        }

        const disposition =
            result.response.headers.get("Content-Disposition") || "";

        const match = disposition.match(
            /NEXA-BANK-Statement-\d{4}-\d{8}-\d{8}\.pdf/
        );

        const filename = match
            ? match[0]
            : "NEXA-BANK-Statement.pdf";

        const url = URL.createObjectURL(result.blob);
        const anchor = document.createElement("a");

        anchor.href = url;
        anchor.download = filename;

        document.body.appendChild(anchor);

        anchor.click();
        anchor.remove();

        setTimeout(() => URL.revokeObjectURL(url), 10000);
    }

    async function downloadStatement(protectedPdf, password) {
        if (!state.statementRequest || busy()) return;

        const generation = state.generation;

        const fromPreview = $("statementPreviewDialog").open;

        const loader = protectedPdf
            ? "passwordDownloadLoading"
            : fromPreview
                ? "statementPreviewLoading"
                : "statementLoading";

        const messageId = protectedPdf
            ? "statementPasswordMessage"
            : fromPreview
                ? "statementPreviewMessage"
                : "statementMessage";

        clearMessage(messageId);

        setStatementBusy(
            true,
            loader,
            "statementLoadingText",
            "Generating your PDF statement..."
        );

        try {
            const result = protectedPdf
                ? await securePost(
                    API.PROTECTED,
                    {
                        ...state.statementRequest,
                        password
                    },
                    true
                )
                : await request(
                    `${API.DOWNLOAD}?${queryString(state.statementRequest)}`,
                    {},
                    true
                );

            if (generation !== state.generation) return;

            savePdf(result, protectedPdf);

            clearPasswords();

            closeDialog("statementPasswordDialog");
            closeDialog("statementDialog");

            toast(
                protectedPdf
                    ? "Protected PDF download started."
                    : "PDF download started."
            );

        } catch (error) {
            if (!state.sessionExpired
                && generation === state.generation) {

                showMessage(messageId, error.message);
            }

        } finally {
            password = undefined;

            if (generation === state.generation) {
                setStatementBusy(false, loader);
            }
        }
    }

    /* ==========================================
       19. PDF PASSWORD VALIDATION
    ========================================== */

    function passwordRules(password, confirmation) {
        return {
            Length: password.length >= 12 && password.length <= 64,
            Uppercase: /[A-Z]/.test(password),
            Lowercase: /[a-z]/.test(password),
            Number: /[0-9]/.test(password),
            Special: /[^A-Za-z0-9]/.test(password),
            Characters: /^[\x21-\x7E]+$/.test(password),
            Match: password.length > 0 && password === confirmation
        };
    }

    function validatePasswordGroup(prefix, passwordId, confirmationId) {
        const password = $(passwordId).value;
        const confirmation = $(confirmationId).value;

        const rules = passwordRules(password, confirmation);

        Object.entries(rules).forEach(([name, valid]) => {
            const node = $(`${prefix}Password${name}`);

            if (!node) return;

            node.classList.toggle("valid", valid);

            const statusIcon = node.querySelector("i");

            if (statusIcon) {
                statusIcon.className = valid
                    ? "fa-solid fa-circle-check"
                    : "fa-solid fa-circle";
            }
        });

        const valid = Object.values(rules).every(Boolean);

        $(`${prefix}PasswordRequirements`)
            .classList.toggle("all-valid", valid);

        return valid;
    }

    function updatePasswordValidation() {
        const downloadValid = validatePasswordGroup(
            "download",
            "statementPdfPassword",
            "statementConfirmPassword"
        );

        const emailValid = validatePasswordGroup(
            "email",
            "statementEmailPassword",
            "statementEmailConfirmPassword"
        );

        disable(
            "confirmProtectedDownloadBtn",
            busy() || !downloadValid || !state.statementRequest
        );

        disable(
            "verifyStatementOtpBtn",
            busy()
                || !emailValid
                || !state.challengeId
                || Date.now() >= state.otpExpiresAt
                || !/^\d{6}$/.test($("statementOtpInput").value)
        );
    }

    const passwordToggles = [
        ["toggleStatementPasswordBtn", "statementPdfPassword"],
        ["toggleStatementConfirmPasswordBtn", "statementConfirmPassword"],
        ["toggleEmailPasswordBtn", "statementEmailPassword"],
        ["toggleEmailConfirmPasswordBtn", "statementEmailConfirmPassword"]
    ];

    function togglePassword(buttonId, inputId) {
        const input = $(inputId);
        const button = $(buttonId);

        const visible = input.type === "password";

        input.type = visible ? "text" : "password";

        button.setAttribute("aria-pressed", String(visible));

        button.setAttribute(
            "aria-label",
            visible ? "Hide password" : "Show password"
        );

        button.replaceChildren(
            icon(
                visible
                    ? "fa-solid fa-eye-slash"
                    : "fa-solid fa-eye"
            )
        );
    }

    function clearPasswords() {
        passwordToggles.forEach(([buttonId, inputId]) => {
            $(inputId).value = "";
            $(inputId).type = "password";

            $(buttonId).setAttribute("aria-pressed", "false");
            $(buttonId).setAttribute("aria-label", "Show password");

            $(buttonId).replaceChildren(
                icon("fa-solid fa-eye")
            );
        });

        updatePasswordValidation();
    }

    /* ==========================================
       20. PROTECTED DOWNLOAD DIALOG
    ========================================== */

    function openPasswordDialog() {
        if (busy() || !state.statementRequest) return;

        clearPasswords();
        clearMessage("statementPasswordMessage");

        closeDialog("statementDialog");
        closeDialog("statementPreviewDialog");

        updateControls();

        openDialog("statementPasswordDialog");
    }

    async function submitProtectedDownload(event) {
        event.preventDefault();

        if (busy()) return;

        if (!validatePasswordGroup(
            "download",
            "statementPdfPassword",
            "statementConfirmPassword"
        )) {
            showMessage(
                "statementPasswordMessage",
                "Please satisfy all password requirements."
            );

            return;
        }

        const password = $("statementPdfPassword").value;

        await downloadStatement(true, password);
    }

    function closePasswordDialog() {
        if (state.statementBusy) return;

        clearPasswords();
        clearMessage("statementPasswordMessage");

        closeDialog("statementPasswordDialog");

        if (state.statement) {
            openDialog("statementPreviewDialog");
        } else if (state.statementRequest) {
            openDialog("statementDialog");
        }
    }

    /* ==========================================
       21. REQUEST STATEMENT EMAIL OTP
    ========================================== */

    function applyOtpChallenge(data) {
        if (!data.success
            || !/^[a-fA-F0-9]{8}-(?:[a-fA-F0-9]{4}-){3}[a-fA-F0-9]{12}$/
                .test(data.challengeId)
            || typeof data.maskedEmail !== "string"
            || !Number.isFinite(data.expiresInSeconds)
            || data.expiresInSeconds <= 0
            || data.expiresInSeconds > 300
            || !Number.isFinite(data.resendAfterSeconds)
            || data.resendAfterSeconds < 0
            || data.resendAfterSeconds > 900) {

            throw new Error("Invalid OTP challenge response.");
        }

        state.challengeId = data.challengeId;

        state.otpExpiresAt =
            Date.now() + data.expiresInSeconds * 1000;

        state.resendAt =
            Date.now() + data.resendAfterSeconds * 1000;

        setText("statementOtpEmail", data.maskedEmail);

        $("statementOtpInput").value = "";

        stopOtpTimer();
        updateOtpTimer();

        state.otpInterval = setInterval(
            updateOtpTimer,
            1000
        );
    }

    async function requestStatementOtp() {
        if (busy() || !state.statementRequest) return;

        const generation = state.generation;
        const fromPreview = $("statementPreviewDialog").open;

        const loader = fromPreview
            ? "statementPreviewLoading"
            : "statementLoading";

        const messageId = fromPreview
            ? "statementPreviewMessage"
            : "statementMessage";

        clearMessage(messageId);
        clearPasswords();

        setStatementBusy(
            true,
            loader,
            "statementLoadingText",
            "Sending security OTP to your registered email..."
        );

        try {
            const data = await securePost(
                API.OTP_REQUEST,
                state.statementRequest
            );

            applyOtpChallenge(data);

            const account = state.accounts.find(
                a => a.id === state.statementRequest.accountId
            );

            setText(
                "otpStatementAccount",
                `${account.accountType} — ${account.maskedAccountNumber}`
            );

            setText(
                "otpStatementPeriod",
                periodLabel(state.statementRequest)
            );

            clearMessage("statementOtpMessage");

            closeDialog("statementDialog");
            closeDialog("statementPreviewDialog");

            openDialog("statementOtpDialog");

            toast("Security OTP request accepted.");

        } catch (error) {
            if (!state.sessionExpired
                && generation === state.generation) {

                showMessage(messageId, error.message);
            }

        } finally {
            if (generation === state.generation) {
                setStatementBusy(false, loader);
            }
        }
    }

    /* ==========================================
       22. OTP COUNTDOWN
    ========================================== */

    function stopOtpTimer() {
        if (state.otpInterval !== null) {
            clearInterval(state.otpInterval);
            state.otpInterval = null;
        }
    }

    function updateOtpTimer() {
        const remaining = state.challengeId
            ? Math.max(
                0,
                Math.ceil((state.otpExpiresAt - Date.now()) / 1000)
            )
            : 0;

        const resend = state.challengeId
            ? Math.max(
                0,
                Math.ceil((state.resendAt - Date.now()) / 1000)
            )
            : 0;

        const minutes = String(Math.floor(remaining / 60))
            .padStart(2, "0");

        const seconds = String(remaining % 60)
            .padStart(2, "0");

        setText(
            "statementOtpTimer",
            state.challengeId ? `${minutes}:${seconds}` : "--:--"
        );

        const timer = $("statementOtpTimer");
        const progress = $("statementOtpProgress");

        progress.max = 300;
        progress.value = Math.min(remaining, 300);

        [timer, progress].forEach(node => {
            node.classList.toggle(
                "warning",
                remaining > 0 && remaining <= 60
            );

            node.classList.toggle(
                "expired",
                !!state.challengeId && remaining === 0
            );
        });

        show(
            "statementOtpExpiredNotice",
            !!state.challengeId && remaining === 0
        );

        setText(
            "statementResendTimer",
            resend > 0
                ? `Resend available in ${resend}s`
                : state.challengeId
                    ? "You may request another OTP."
                    : ""
        );

        disable(
            "resendStatementOtpBtn",
            busy() || !state.challengeId || resend > 0
        );

        disable(
            "statementOtpInput",
            busy() || !state.challengeId || remaining === 0
        );

        updatePasswordValidation();
    }

    /* ==========================================
       23. RESEND STATEMENT OTP
    ========================================== */

    async function resendStatementOtp() {
        if (busy()
            || !state.challengeId
            || Date.now() < state.resendAt) return;

        const generation = state.generation;

        clearMessage("statementOtpMessage");

        setStatementBusy(
            true,
            "statementOtpLoading",
            "statementOtpLoadingText",
            "Sending a new security OTP..."
        );

        try {
            const data = await securePost(
                API.OTP_RESEND,
                { challengeId: state.challengeId }
            );

            applyOtpChallenge(data);

            showMessage(
                "statementOtpMessage",
                "New OTP requested. Use the latest verification code.",
                "success"
            );

        } catch (error) {
            if (!state.sessionExpired
                && generation === state.generation) {

                if (error.code === "INVALID_CHALLENGE"
                    || error.code === "OTP_SEND_LIMIT_REACHED"
                    || error.code === "ATTEMPT_LIMIT_REACHED") {

                    clearOtpState();

                    showMessage(
                        "statementOtpMessage",
                        `${error.message} Close this dialog before trying again.`
                    );

                } else {
                    state.resendAt = Date.now() + 60000;

                    showMessage(
                        "statementOtpMessage",
                        error.message
                    );
                }
            }

        } finally {
            if (generation === state.generation) {
                setStatementBusy(false, "statementOtpLoading");
            }
        }
    }

    /* ==========================================
       24. VERIFY OTP AND SEND PDF EMAIL
    ========================================== */

    async function verifyStatementOtp(event) {
        event.preventDefault();

        if (busy() || !state.challengeId) return;

        clearMessage("statementOtpMessage");

        const otp = $("statementOtpInput").value;
        const password = $("statementEmailPassword").value;

        if (!/^\d{6}$/.test(otp)) {
            showMessage(
                "statementOtpMessage",
                "Enter a valid six-digit OTP."
            );

            return;
        }

        if (Date.now() >= state.otpExpiresAt) {
            showMessage(
                "statementOtpMessage",
                "Your OTP has expired. Request a new OTP."
            );

            return;
        }

        if (!validatePasswordGroup(
            "email",
            "statementEmailPassword",
            "statementEmailConfirmPassword"
        )) {
            showMessage(
                "statementOtpMessage",
                "Please satisfy all PDF password requirements."
            );

            return;
        }

        const generation = state.generation;

        setStatementBusy(
            true,
            "statementOtpLoading",
            "statementOtpLoadingText",
            "Verifying OTP and submitting your encrypted statement..."
        );

        try {
            const data = await securePost(
                API.OTP_VERIFY,
                {
                    challengeId: state.challengeId,
                    otp,
                    pdfPassword: password
                }
            );

            if (!data.success
                || data.otpConsumed !== true
                || !data.deliveryReference
                || !data.statementReference) {

                throw new Error("Email submission could not be confirmed.");
            }

            clearOtpState();

            closeDialog("statementOtpDialog");

            showDeliveryResult(data, true);

        } catch (error) {
            if (state.sessionExpired
                || generation !== state.generation) return;

            $("statementOtpInput").value = "";

            if (error.code === "INVALID_OTP") {
                showMessage(
                    "statementOtpMessage",
                    error.message
                );

            } else if (error.code === "OTP_EXPIRED") {
                state.otpExpiresAt = 0;

                showMessage(
                    "statementOtpMessage",
                    "OTP expired. Please request a new code."
                );

            } else if (
                error.code === "ATTEMPT_LIMIT_REACHED"
                || error.code === "INVALID_CHALLENGE"
                || error.code === "OTP_SEND_LIMIT_REACHED"
            ) {
                clearOtpState();

                showMessage(
                    "statementOtpMessage",
                    error.message
                );

            } else {
                const maskedEmail =
                    $("statementOtpEmail").textContent;

                clearOtpState();

                closeDialog("statementOtpDialog");

                showDeliveryResult(
                    {
                        maskedEmail,
                        ...(error.data || {}),
                        message:
                            "Email submission could not be confirmed. Check your inbox before requesting another statement."
                    },
                    false
                );
            }

        } finally {
            clearPasswords();

            if (generation === state.generation) {
                setStatementBusy(false, "statementOtpLoading");
            }
        }
    }

    /* ==========================================
       25. CANCEL OTP CHALLENGE
    ========================================== */

    function clearOtpState() {
        stopOtpTimer();

        state.challengeId = null;
        state.otpExpiresAt = 0;
        state.resendAt = 0;

        $("statementOtpInput").value = "";

        clearPasswords();
        updateOtpTimer();
    }

    async function cancelStatementOtp() {
        if (state.statementBusy) return;

        const challengeId = state.challengeId;
        const generation = state.generation;

        if (challengeId) {
            setStatementBusy(
                true,
                "statementOtpLoading",
                "statementOtpLoadingText",
                "Cancelling verification request..."
            );

            try {
                await securePost(
                    API.OTP_CANCEL,
                    { challengeId }
                );

            } catch {
                if (!state.sessionExpired) {
                    toast(
                        "Server cancellation could not be confirmed. The OTP will expire automatically.",
                        "warning"
                    );
                }
            } finally {
                if (generation === state.generation) {
                    setStatementBusy(false, "statementOtpLoading");
                }
            }
        }

        if (generation !== state.generation) return;

        clearOtpState();

        clearMessage("statementOtpMessage");

        closeDialog("statementOtpDialog");

        if (state.statement) {
            openDialog("statementPreviewDialog");
        } else if (state.statementRequest) {
            openDialog("statementDialog");
        }
    }

    /* ==========================================
       26. STATEMENT EMAIL DELIVERY RESULT
    ========================================== */

    function showDeliveryResult(data, success) {
        state.deliveryReference =
            typeof data.deliveryReference === "string"
                ? data.deliveryReference
                : null;

        const statusIcon = $("statementDeliveryIcon");

        statusIcon.className =
            `delivery-status-icon ${success ? "success" : "warning"}`;

        statusIcon.replaceChildren(
            icon(
                success
                    ? "fa-solid fa-envelope-circle-check"
                    : "fa-solid fa-triangle-exclamation"
            )
        );

        setText(
            "statementDeliveryHeading",
            success
                ? "Statement Submitted Successfully"
                : "Delivery Could Not Be Confirmed"
        );

        setText(
            "statementDeliveryDescription",
            success
                ? "Your encrypted statement has been submitted to your registered email address."
                : data.message
        );

        const status = $("statementDeliveryStatus");

        status.className = success ? "success" : "warning";

        status.textContent = success
            ? "Accepted by Mail Server"
            : "Unconfirmed";

        setText("statementDeliveryEmail", data.maskedEmail);
        setText("statementDeliveryReference", data.statementReference);
        setText("statementMailReference", state.deliveryReference);

        setText(
            "statementDeliveryTime",
            formatDate(data.submittedAt)
        );

        setText(
            "statementDeliveryProtection",
            success ? "AES-256 Password Protected" : "Not confirmed"
        );

        $("statementDeliveryProtection").className =
            success ? "protected" : "";

        show("statementDeliveryNotice", success);
        show("statementDeliveryWarning", !success);

        disable(
            "copyStatementMailReferenceBtn",
            !state.deliveryReference
        );

        openDialog("statementDeliveryDialog");
    }

    /* ==========================================
       27. CLEAR SENSITIVE STATEMENT DATA
    ========================================== */

    function clearStatementData() {
        state.statement = null;
        state.statementRequest = null;
        state.deliveryReference = null;

        clearOtpState();

        $("statementPreviewBody").replaceChildren();

        [
            "previewStatementReference",
            "previewCustomerName",
            "previewAccountNumber",
            "previewAccountType",
            "previewStatementPeriod",
            "previewOpeningBalance",
            "previewTotalCredits",
            "previewTotalDebits",
            "previewClosingBalance",
            "previewGeneratedAt",
            "statementOtpEmail",
            "otpStatementAccount",
            "otpStatementPeriod",
            "statementDeliveryEmail",
            "statementDeliveryReference",
            "statementMailReference",
            "statementDeliveryTime",
            "statementDeliveryProtection",
            "statementDeliveryStatus",
            "statementDeliveryHeading",
            "statementDeliveryDescription"
        ].forEach(id => setText(id, "—"));

        [
            "statementMessage",
            "statementPreviewMessage",
            "statementPasswordMessage",
            "statementOtpMessage"
        ].forEach(clearMessage);

        [
            "statementPreviewContent",
            "statementLoading",
            "statementPreviewLoading",
            "passwordDownloadLoading",
            "statementOtpLoading",
            "statementDeliveryNotice",
            "statementDeliveryWarning"
        ].forEach(id => show(id, false));

        disable("copyStatementMailReferenceBtn");

        statementDialogs.forEach(closeDialog);
    }

    function closeStatementFlow() {
        if (state.statementBusy) return;

        clearStatementData();
        updateControls();
    }

    /* ==========================================
       28. REFRESH HISTORY
    ========================================== */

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

        renderSummary();
    }

    async function refreshHistory() {
        if (busy()) return;

        const generation = state.generation;

        state.loading = true;

        clearMessage("pageMessage");
        clearHistory();
        updateControls();

        try {
            await loadHistory();

        } catch (error) {
            if (!state.sessionExpired
                && generation === state.generation) {

                clearHistory();

                setText(
                    "transactionResultCount",
                    "Transaction history unavailable"
                );

                showMessage("pageMessage", error.message);
            }

        } finally {
            if (generation === state.generation) {
                state.loading = false;
                updateControls();
            }
        }
    }

    async function refreshAll() {
        if (busy()
            || statementOpen()
            || $("transactionDetailsDialog").open
            || $("logoutDialog").open) return;

        const generation = state.generation;

        state.loading = true;

        clearHistory();
        clearMessage("pageMessage");
        updateControls();

        try {
            await loadProfile();
            await loadAccounts();

            if (state.filters.accountId
                && !state.accounts.some(
                    a => a.id === state.filters.accountId
                )) {

                state.filters = {};
                state.page = 0;

                $("transactionFilterForm").reset();
                updateCustomDates();
            }

            await loadHistory();

            toast("Transaction history refreshed.");

        } catch {
            if (!state.sessionExpired
                && generation === state.generation) {

                clearSensitiveData();

                show("pageLoader");
                show("retryLoadBtn");

                setText(
                    "loaderMessage",
                    "Unable to refresh banking information."
                );
            }

        } finally {
            if (generation === state.generation) {
                state.loading = false;
                updateControls();
            }
        }
    }

    /* ==========================================
       29. MOBILE SIDEBAR
    ========================================== */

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

    /* ==========================================
       30. SESSION SECURITY
    ========================================== */

    function clearSensitiveData() {
        state.user = null;
        state.accounts = [];
        state.filters = {};
        state.page = 0;

        clearHistory();
        clearStatementData();
        closeDetails();

        $("accountFilter").replaceChildren(
            new Option("All Accounts", "")
        );

        $("statementAccount").replaceChildren(
            new Option("Choose Account", "")
        );

        $("transactionFilterForm").reset();
        $("toastContainer").replaceChildren();

        setText("profileName", "Customer");
        setText("profileAvatar", "U");
        setText("profileRole", "Personal Banking");

        show("adminNavBtn", false);
        show("transactionsApp", false);
    }

    function expireSession() {
        if (state.sessionExpired) return;

        state.sessionExpired = true;

        cancelRequests();

        state.loading = false;
        state.statementBusy = false;

        clearSensitiveData();
        closeSidebar();

        show("pageLoader", false);

        document.querySelectorAll("dialog[open]")
            .forEach(dialog => dialog.close());

        openDialog("sessionExpiredDialog");
    }

    /* ==========================================
       31. SECURE LOGOUT
    ========================================== */

    function openLogoutDialog() {
        if (busy() || statementOpen()) return;

        clearMessage("logoutMessage");
        closeSidebar();

        openDialog("logoutDialog");
    }

    async function logout() {
        if (state.loggingOut || state.sessionExpired) return;

        state.loggingOut = true;

        cancelRequests();
        clearSensitiveData();

        disable("confirmLogoutBtn");
        disable("cancelLogoutBtn");

        clearMessage("logoutMessage");

        try {
            const data = await securePost(API.LOGOUT);

            if (!data.success) {
                throw new Error("Logout not confirmed.");
            }

            location.replace("/login.html");

        } catch {
            if (!state.sessionExpired) {
                showMessage(
                    "logoutMessage",
                    "Logout could not be confirmed. Please retry."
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

    /* ==========================================
       32. INITIALIZE APPLICATION
    ========================================== */

    async function initialize() {
        if (busy()) return;

        const generation = state.generation;

        state.loading = true;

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
            updateCustomDates();

            await loadHistory();

            show("pageLoader", false);
            show("transactionsApp");

        } catch {
            if (!state.sessionExpired
                && generation === state.generation) {

                clearSensitiveData();

                setText(
                    "loaderMessage",
                    "Unable to load transaction history. Please try again."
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
    /* ==========================================
       MONEY TRANSFER INTEGRATION
       NEXA BANK - VERSION 5.0
    ========================================== */

    const TRANSACTION_TYPES = Object.freeze({

        DEPOSIT: {
            label: "Deposit",
            title: "Money Deposit",
            credit: true,
            css: "deposit",
            icon: "fa-solid fa-arrow-down"
        },

        WITHDRAWAL: {
            label: "Withdrawal",
            title: "Money Withdrawal",
            credit: false,
            css: "withdrawal",
            icon: "fa-solid fa-arrow-up"
        },

        TRANSFER_IN: {
            label: "Incoming Transfer",
            title: "Money Received",
            credit: true,
            css: "transfer-in",
            icon: "fa-solid fa-arrow-down"
        },

        TRANSFER_OUT: {
            label: "Outgoing Transfer",
            title: "Money Sent",
            credit: false,
            css: "transfer-out",
            icon: "fa-solid fa-paper-plane"
        }

    });

    function getTransactionType(type) {

        if (!Object.hasOwn(TRANSACTION_TYPES, type)) {
            throw new Error("Invalid transaction type.");
        }

        return TRANSACTION_TYPES[type];
    }

    /* ==========================================
       TRANSFER AMOUNT FORMATTING
    ========================================== */

    transactionAmount = function (transaction) {

        if (state.hideBalance) {
            return "₹ ••••••";
        }

        const type = getTransactionType(
            transaction.transactionType
        );

        return (type.credit ? "+" : "-")
            + formatMoney(transaction.amount);
    };

    /* ==========================================
       TRANSACTION VALIDATION
    ========================================== */

    validateTransaction = function (transaction) {

        if (!transaction
            || !validId(transaction.id)
            || !validId(transaction.accountId)
            || transaction.transactionStatus !== "COMPLETED"
            || transaction.currency !== "INR"
            || !/^NEXA-[A-F0-9]{32}$/.test(
                transaction.transactionReference
            )) {

            throw new Error("Invalid transaction record.");
        }

        const type = getTransactionType(
            transaction.transactionType
        );

        const account = state.accounts.find(
            item => item.id === Number(transaction.accountId)
        );

        if (!account
            || account.maskedAccountNumber
                !== transaction.maskedAccountNumber
            || account.accountType !== transaction.accountType) {

            throw new Error("Invalid transaction account.");
        }

        const amount = toPaise(transaction.amount);

        const previous = toPaise(
            transaction.previousBalance
        );

        const updated = toPaise(
            transaction.updatedBalance
        );

        const expected = type.credit
            ? previous + amount
            : previous - amount;

        if (amount <= 0n
            || previous < 0n
            || updated < 0n
            || updated !== expected
            || !transaction.createdAt
            || !Number.isFinite(
                new Date(transaction.createdAt).getTime()
            )) {

            throw new Error(
                "Transaction verification failed."
            );
        }

        return transaction;
    };

    /* ==========================================
       FINANCIAL SUMMARY VALIDATION
    ========================================== */

    validateSummary = function (summary) {

        if (!summary || summary.currency !== "INR") {
            throw new Error("Invalid financial summary.");
        }

        const deposits = toPaise(
            summary.totalDeposits
        );

        const withdrawals = toPaise(
            summary.totalWithdrawals
        );

        const transferIn = toPaise(
            summary.totalTransferIn
        );

        const transferOut = toPaise(
            summary.totalTransferOut
        );

        const credits = toPaise(
            summary.totalCredits
        );

        const debits = toPaise(
            summary.totalDebits
        );

        const net = toPaise(
            summary.netCashFlow
        );

        const amounts = [
            deposits,
            withdrawals,
            transferIn,
            transferOut,
            credits,
            debits
        ];

        if (amounts.some(amount => amount < 0n)
            || deposits + transferIn !== credits
            || withdrawals + transferOut !== debits
            || credits - debits !== net) {

            throw new Error(
                "Financial summary verification failed."
            );
        }

        const counts = [
            summary.totalTransactions,
            summary.depositCount,
            summary.withdrawalCount,
            summary.transferInCount,
            summary.transferOutCount,
            summary.creditCount,
            summary.debitCount,
            summary.transferCount
        ];

        if (counts.some(
            count => !Number.isSafeInteger(count)
                || count < 0
        )) {

            throw new Error("Invalid transaction counts.");
        }

        if (
            summary.depositCount
                + summary.transferInCount
                !== summary.creditCount

            || summary.withdrawalCount
                + summary.transferOutCount
                !== summary.debitCount

            || summary.transferInCount
                + summary.transferOutCount
                !== summary.transferCount

            || summary.creditCount
                + summary.debitCount
                !== summary.totalTransactions
        ) {

            throw new Error(
                "Transaction totals do not match."
            );
        }

        const groups = [
            [deposits, summary.depositCount],
            [withdrawals, summary.withdrawalCount],
            [transferIn, summary.transferInCount],
            [transferOut, summary.transferOutCount]
        ];

        if (groups.some(([amount, count]) =>
            (count === 0 && amount !== 0n)
            || (count > 0 && amount < BigInt(count))
        )) {

            throw new Error(
                "Transaction amounts and counts do not match."
            );
        }

        return summary;
    };

    /* ==========================================
       FINANCIAL SUMMARY CARDS
    ========================================== */

    const originalRenderSummary = renderSummary;

    renderSummary = function () {

        originalRenderSummary();

        const summary = state.summary;

        const amountFields = [
            "totalTransferIn",
            "totalTransferOut",
            "totalCredits",
            "totalDebits"
        ];

        amountFields.forEach(id => {

            setText(
                id,
                summary
                    ? formatMoney(summary[id])
                    : "—"
            );

        });

        const countFields = [
            "transferInCount",
            "transferOutCount",
            "creditCount",
            "debitCount"
        ];

        countFields.forEach(id => {

            setText(
                id,
                summary ? summary[id] : "—"
            );

        });

        const netElement = $("netCashFlow");

        if (netElement) {

            netElement.classList.remove(
                "positive",
                "negative",
                "neutral"
            );

            if (summary && !state.hideBalance) {

                const net = toPaise(
                    summary.netCashFlow
                );

                netElement.classList.add(
                    net > 0n
                        ? "positive"
                        : net < 0n
                            ? "negative"
                            : "neutral"
                );
            }
        }
    };

    /* ==========================================
       TRANSFER TRANSACTION TABLE
    ========================================== */

    renderTransactions = function () {

        const body = $("transactionsBody");

        body.replaceChildren();

        const fragment =
            document.createDocumentFragment();

        state.transactions.forEach(transaction => {

            const type = getTransactionType(
                transaction.transactionType
            );

            const row = element("tr");

            const transactionCell = element("td");

            const info = element(
                "div",
                "",
                "transaction-info"
            );

            const transactionIcon = element(
                "div",
                "",
                `transaction-icon ${type.css}`
            );

            transactionIcon.dataset.type =
                transaction.transactionType;

            transactionIcon.appendChild(
                icon(type.icon)
            );

            const text = element("div");

            text.append(

                element(
                    "strong",
                    type.label
                ),

                element(
                    "small",
                    state.hideBalance
                        ? "••••••"
                        : transaction.description || ""
                )

            );

            info.append(transactionIcon, text);

            transactionCell.appendChild(info);

            const accountCell = element("td");

            accountCell.append(

                element(
                    "strong",
                    transaction.accountType
                ),

                element(
                    "div",
                    transaction.maskedAccountNumber
                )

            );

            const referenceCell = element(
                "td",
                transaction.transactionReference,
                "transaction-reference"
            );

            const amountClass = type.credit
                ? "amount-positive amount-credit"
                : "amount-negative amount-debit";

            const amountCell = element(
                "td",
                transactionAmount(transaction),
                `transaction-amount financial-amount ${amountClass}`
            );

            const statusCell = element("td");

            statusCell.appendChild(

                element(
                    "span",
                    "Completed",
                    "status-badge status-completed"
                )

            );

            const actionCell = element("td");

            const button = element(
                "button",
                "",
                "view-details-btn"
            );

            button.type = "button";

            button.title =
                "View transaction details";

            button.setAttribute(
                "aria-label",
                "View transaction details"
            );

            button.disabled = busy();

            button.appendChild(
                icon("fa-solid fa-eye")
            );

            button.addEventListener(
                "click",
                () => openDetails(transaction.id)
            );

            actionCell.appendChild(button);

            row.append(

                transactionCell,

                accountCell,

                referenceCell,

                element(
                    "td",
                    formatDate(transaction.createdAt)
                ),

                amountCell,

                statusCell,

                actionCell

            );

            fragment.appendChild(row);

        });

        body.appendChild(fragment);

        const hasRecords =
            state.transactions.length > 0;

        show("emptyState", !hasRecords);

        show(
            "transactionTableWrapper",
            hasRecords
        );

        setText(
            "transactionResultCount",
            `${state.totalElements.toLocaleString("en-IN")} transaction records`
        );
    };

    /* ==========================================
       TRANSFER SEARCH AND FILTERS
    ========================================== */

    applyFilters = async function (event) {

        event.preventDefault();

        if (busy()) return;

        clearMessage("filterMessage");

        try {

            const reference =
                $("referenceSearch")
                    .value.trim().toUpperCase();

            const accountId =
                $("accountFilter").value;

            const type =
                $("typeFilter").value;

            if (reference
                && !/^NEXA-[A-F0-9]{32}$/.test(
                    reference
                )) {

                throw new Error(
                    "Enter a valid full transaction reference."
                );
            }

            if (accountId
                && !state.accounts.some(
                    account =>
                        account.id === Number(accountId)
                )) {

                throw new Error("Invalid account.");
            }

            if (type) {
                getTransactionType(type);
            }

            state.filters = {

                ...(reference
                    ? { reference }
                    : {}),

                ...(accountId
                    ? { accountId: Number(accountId) }
                    : {}),

                ...(type
                    ? { type }
                    : {}),

                ...dateRange(
                    $("datePreset").value,
                    $("startDate").value,
                    $("endDate").value
                )

            };

            state.page = 0;

            await refreshHistory();

        } catch (error) {

            showMessage(
                "filterMessage",
                error.message
            );
        }
    };

    /* ==========================================
       ACTIVE FILTER LABELS
    ========================================== */

    const originalRenderActiveFilters =
        renderActiveFilters;

    renderActiveFilters = function () {

        originalRenderActiveFilters();

        const container = $("activeFilters");

        if (!container) return;

        container.querySelectorAll(".filter-chip")
            .forEach(chip => {

                const value = chip.textContent;

                if (Object.hasOwn(
                    TRANSACTION_TYPES,
                    value
                )) {

                    chip.textContent =
                        TRANSACTION_TYPES[value].label;
                }

            });
    };

    /* ==========================================
       TRANSFER TRANSACTION DETAILS
    ========================================== */

    const originalRenderTransactionDetails =
        renderTransactionDetails;

    renderTransactionDetails = function () {

        const transaction =
            state.selectedTransaction;

        if (!transaction) return;

        originalRenderTransactionDetails();

        const type = getTransactionType(
            transaction.transactionType
        );

        const receiptIcon =
            $("detailTransactionIcon");

        receiptIcon.className =
            `receipt-icon ${type.css}`;

        receiptIcon.dataset.type =
            transaction.transactionType;

        receiptIcon.replaceChildren(
            icon(type.icon)
        );

        setText(
            "detailTransactionType",
            type.title
        );

        setText(
            "detailAmount",
            transactionAmount(transaction)
        );

        const amount = $("detailAmount");

        amount.classList.remove(
            "amount-positive",
            "amount-negative",
            "amount-credit",
            "amount-debit"
        );

        amount.classList.add(
            type.credit
                ? "amount-positive"
                : "amount-negative",

            type.credit
                ? "amount-credit"
                : "amount-debit"
        );
    };

    /* ==========================================
       TRANSFER BANK STATEMENT VALIDATION
    ========================================== */

    const originalValidateStatement =
        validateStatement;

    validateStatement = function (data) {

        if (!data
            || !Array.isArray(data.transactions)
            || data.transactions.length > 5000) {

            throw new Error(
                "Invalid bank statement response."
            );
        }

        if (!Number.isSafeInteger(data.creditCount)
            || !Number.isSafeInteger(data.debitCount)
            || !Number.isSafeInteger(data.totalTransactions)
            || data.creditCount < 0
            || data.debitCount < 0
            || data.creditCount + data.debitCount
                !== data.totalTransactions) {

            throw new Error(
                "Invalid statement transaction counts."
            );
        }

        const normalizedTransactions =
            data.transactions.map(transaction => {

                const type = getTransactionType(
                    transaction.transactionType
                );

                const credit = toPaise(
                    transaction.credit
                );

                const debit = toPaise(
                    transaction.debit
                );

                if (
                    type.credit
                        ? credit <= 0n || debit !== 0n
                        : debit <= 0n || credit !== 0n
                ) {

                    throw new Error(
                        "Invalid statement credit or debit."
                    );
                }

                return {

                    ...transaction,

                    transactionType: type.credit
                        ? "DEPOSIT"
                        : "WITHDRAWAL"

                };

            });

        /*
         * Reuse the existing statement verification.
         * Only the temporary validation copy is
         * normalized to credit and debit categories.
         * Original transaction types are preserved.
         */

        originalValidateStatement({

            ...data,

            transactions: normalizedTransactions

        });

        return data;
    };

    /* ==========================================
       TRANSFER BANK STATEMENT PREVIEW
    ========================================== */

    const originalRenderStatementPreview =
        renderStatementPreview;

    renderStatementPreview = function () {

        originalRenderStatementPreview();

        if (!state.statement) return;

        const body = $("statementPreviewBody");

        const rows = body.querySelectorAll("tr");

        state.statement.transactions.forEach(
            (transaction, index) => {

                const row = rows[index];

                if (!row || row.cells.length !== 6) {
                    return;
                }

                const type = getTransactionType(
                    transaction.transactionType
                );

                const descriptionCell = row.cells[1];

                const creditCell = row.cells[3];

                const debitCell = row.cells[4];

                if (state.hideBalance) {

                    descriptionCell.textContent =
                        "••••••";

                } else {

                    const label = element(
                        "strong",
                        type.label
                    );

                    if (transaction.transactionType
                        === "TRANSFER_IN") {

                        label.classList.add(
                            "transfer-in-label"
                        );
                    }

                    if (transaction.transactionType
                        === "TRANSFER_OUT") {

                        label.classList.add(
                            "transfer-out-label"
                        );
                    }

                    descriptionCell.replaceChildren(
                        label
                    );

                    if (transaction.description) {

                        descriptionCell.appendChild(
                            element(
                                "div",
                                transaction.description
                            )
                        );
                    }
                }

                creditCell.classList.add(
                    "statement-credit"
                );

                debitCell.classList.add(
                    "statement-debit"
                );

            }
        );
    };

    /* ==========================================
       END OF MONEY TRANSFER INTEGRATION
    ========================================== */
    /* ==========================================
       33. TRANSACTION EVENT LISTENERS
    ========================================== */

    on("transactionFilterForm", "submit", applyFilters);

    on("resetFiltersBtn", "click", resetFilters);
    on("clearEmptyFiltersBtn", "click", resetFilters);

    on("datePreset", "change", updateCustomDates);

    on("pageSize", "change", async () => {
        if (busy()) return;

        const size = Number($("pageSize").value);

        if (![10, 20, 50, 100].includes(size)) return;

        state.size = size;
        state.page = 0;

        await refreshHistory();
    });

    on("firstPageBtn", "click", () => changePage(0));

    on(
        "previousPageBtn",
        "click",
        () => changePage(state.page - 1)
    );

    on(
        "nextPageBtn",
        "click",
        () => changePage(state.page + 1)
    );

    on(
        "lastPageBtn",
        "click",
        () => changePage(state.totalPages - 1)
    );

    on("refreshTransactionsBtn", "click", refreshAll);

    on("toggleBalanceBtn", "click", togglePrivacy);

    on("closeDetailsBtn", "click", closeDetails);
    on("doneDetailsBtn", "click", closeDetails);

    on("copyReferenceBtn", "click", () => {
        copyText(
            state.selectedTransaction?.transactionReference
        );
    });

    on("transactionDetailsDialog", "cancel", event => {
        event.preventDefault();
        closeDetails();
    });

    /* ==========================================
       34. STATEMENT EVENT LISTENERS
    ========================================== */

    on(
        "openStatementBtn",
        "click",
        () => openStatement("view")
    );

    on(
        "viewStatementBtn",
        "click",
        () => openStatement("view")
    );

    on(
        "downloadStatementBtn",
        "click",
        () => openStatement("download")
    );

    on(
        "emailStatementBtn",
        "click",
        () => openStatement("email")
    );

    on("statementPeriod", "change", updateStatementOptions);
    on("statementAction", "change", updateStatementOptions);

    on("statementForm", "submit", submitStatement);

    on("closeStatementBtn", "click", closeStatementFlow);
    on("cancelStatementBtn", "click", closeStatementFlow);

    on(
        "closeStatementPreviewBtn",
        "click",
        closeStatementFlow
    );

    on("previewDownloadBtn", "click", () => {
        if (busy()) return;

        if (window.confirm(
            "Download an unencrypted PDF statement?"
        )) {
            downloadStatement(false);
        }
    });

    on(
        "previewProtectedDownloadBtn",
        "click",
        openPasswordDialog
    );

    on(
        "previewEmailBtn",
        "click",
        requestStatementOtp
    );

    /* ==========================================
       35. PASSWORD EVENT LISTENERS
    ========================================== */

    passwordToggles.forEach(([buttonId, inputId]) => {
        on(buttonId, "click", () => {
            togglePassword(buttonId, inputId);
        });

        on(inputId, "input", updatePasswordValidation);
    });

    on(
        "statementPasswordForm",
        "submit",
        submitProtectedDownload
    );

    on(
        "closePasswordDialogBtn",
        "click",
        closePasswordDialog
    );

    on(
        "cancelPasswordDownloadBtn",
        "click",
        closePasswordDialog
    );

    /* ==========================================
       36. OTP EVENT LISTENERS
    ========================================== */

    on("statementOtpInput", "input", () => {
        const input = $("statementOtpInput");

        input.value = input.value
            .replace(/[^0-9]/g, "")
            .slice(0, 6);

        updatePasswordValidation();
    });

    on(
        "resendStatementOtpBtn",
        "click",
        resendStatementOtp
    );

    on(
        "statementOtpForm",
        "submit",
        verifyStatementOtp
    );

    on(
        "closeStatementOtpBtn",
        "click",
        cancelStatementOtp
    );

    on(
        "cancelStatementOtpBtn",
        "click",
        cancelStatementOtp
    );

    on(
        "closeStatementDeliveryBtn",
        "click",
        closeStatementFlow
    );

    on(
        "doneStatementDeliveryBtn",
        "click",
        closeStatementFlow
    );

    on(
        "copyStatementMailReferenceBtn",
        "click",
        () => copyText(state.deliveryReference)
    );

    statementDialogs.forEach(id => {
        on(id, "cancel", event => {
            event.preventDefault();

            if (state.statementBusy) return;

            if (id === "statementOtpDialog") {
                cancelStatementOtp();

            } else if (id === "statementPasswordDialog") {
                closePasswordDialog();

            } else {
                closeStatementFlow();
            }
        });
    });

    /* ==========================================
       37. NAVIGATION AND LOGOUT EVENTS
    ========================================== */

    on("menuToggleBtn", "click", () => {
        if ($("sidebar").classList.contains("open")) {
            closeSidebar();
        } else {
            openSidebar();
        }
    });

    on("sidebarOverlay", "click", closeSidebar);

    on("logoutBtn", "click", openLogoutDialog);
    on("confirmLogoutBtn", "click", logout);

    on("cancelLogoutBtn", "click", () => {
        if (state.loggingOut) return;

        closeDialog("logoutDialog");

        if (!state.user) initialize();
    });

    on("logoutDialog", "cancel", event => {
        event.preventDefault();

        if (!state.loggingOut) {
            closeDialog("logoutDialog");

            if (!state.user) initialize();
        }
    });

    on("sessionExpiredDialog", "cancel", event => {
        event.preventDefault();
    });

    on("retryLoadBtn", "click", initialize);

    /* ==========================================
       38. PAGE LIFECYCLE SECURITY
    ========================================== */

    document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "visible") {
            updateOtpTimer();

            if (!busy()
                && state.user
                && !statementOpen()
                && !$("transactionDetailsDialog").open
                && !$("logoutDialog").open) {

                refreshAll();
            }
        }
    });

    window.addEventListener("online", () => {
        if (state.user && !statementOpen() && !busy()) {
            refreshAll();
        }
    });

    window.addEventListener("pagehide", () => {
        cancelRequests();

        state.loading = false;
        state.statementBusy = false;

        clearSensitiveData();
    });

    window.addEventListener("pageshow", event => {
        if (event.persisted) {
            location.reload();
        }
    });

    /* ==========================================
       39. START NEXA BANK
    ========================================== */

    updateCustomDates();
    updateStatementOptions();
    updateControls();

    initialize();

});
