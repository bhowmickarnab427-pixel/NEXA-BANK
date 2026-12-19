"use strict";

/* ==========================================
   NEXA BANK - DEPOSIT MONEY
   Secure Transaction Integration
========================================== */

document.addEventListener("DOMContentLoaded", () => {

    const API = Object.freeze({

        profile: "/api/user/me",

        accounts: "/api/accounts",

        deposit: "/api/transactions/deposit",

        history: "/api/transactions/type/DEPOSIT?page=0&size=10",

        csrf: "/api/auth/csrf",

        logout: "/api/auth/logout"

    });

    const MAX_AMOUNT = 100000000n;

    const MAX_BALANCE = 9999999999999999999n;

    const $ = id => document.getElementById(id);

    const state = {

        user: null,

        accounts: [],

        accountsLoaded: false,

        loading: false,

        historyLoading: false,

        processing: false,

        loggingOut: false,

        sessionExpired: false,

        pendingTransaction: null,

        uncertainTransaction: false,

        receipt: null,

        generation: 0

    };

    const activeRequests = new Set();


    /* ==========================================
       API ERROR CLASS
    ========================================== */

    class ApiError extends Error {

        constructor(message, status = 0, code = null) {

            super(message);

            this.name = "ApiError";

            this.status = status;

            this.code = code;

        }

    }


    /* ==========================================
       SECURE API REQUEST
    ========================================== */

    async function apiRequest(url, options = {}) {

        if (state.sessionExpired) {

            throw new ApiError(
                "Session expired.",
                401
            );

        }

        const controller = new AbortController();

        activeRequests.add(controller);

        const generation = state.generation;

        const timeout = setTimeout(() => {

            controller.abort();

        }, 20000);

        try {

            const response = await fetch(url, {

                ...options,

                credentials: "same-origin",

                cache: "no-store",

                redirect: "error",

                signal: controller.signal,

                headers: {

                    "Accept": "application/json",

                    ...(options.headers || {})

                }

            });

            if (generation !== state.generation) {

                throw new ApiError(
                    "Request cancelled."
                );

            }

            if (response.status === 401) {

                expireSession();

                throw new ApiError(
                    "Please log in again.",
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

            if (!response.ok || data.success !== true) {

                throw new ApiError(

                    typeof data.message === "string"
                        ? data.message
                        : "Request could not be completed.",

                    response.status,

                    data.errorCode || null

                );

            }

            return data;

        } catch (error) {

            if (error instanceof ApiError) {

                throw error;

            }

            if (error.name === "AbortError") {

                throw new ApiError(
                    "Request timed out or was cancelled."
                );

            }

            throw new ApiError(
                "Unable to communicate with the banking server."
            );

        } finally {

            clearTimeout(timeout);

            activeRequests.delete(controller);

        }

    }


    /* ==========================================
       CSRF PROTECTION
    ========================================== */

    async function getCsrfToken() {

        const data = await apiRequest(API.csrf);

        if (

            typeof data.token !== "string" ||

            !data.token ||

            typeof data.headerName !== "string" ||

            data.headerName.toLowerCase() !== "x-csrf-token"

        ) {

            throw new ApiError(
                "Unable to establish secure transaction protection."
            );

        }

        return {

            headerName: data.headerName,

            token: data.token

        };

    }


    async function securePost(url, body) {

        const csrf = await getCsrfToken();

        return apiRequest(url, {

            method: "POST",

            headers: {

                "Content-Type": "application/json",

                [csrf.headerName]: csrf.token

            },

            body: JSON.stringify(body)

        });

    }


    /* ==========================================
       MONEY VALIDATION
       Integer Paise Using BigInt
    ========================================== */

    function toPaise(value) {

        if (typeof value === "number") {

            if (

                !Number.isFinite(value) ||

                value < 0 ||

                value > Number.MAX_SAFE_INTEGER / 100

            ) {

                throw new Error(
                    "Unsupported money value."
                );

            }

        } else if (typeof value !== "string") {

            throw new Error(
                "Invalid money value."
            );

        }

        const text = String(value).trim();

        if (!/^\d{1,17}(\.\d{1,2})?$/.test(text)) {

            throw new Error(
                "Invalid money format."
            );

        }

        const [rupees, fraction = ""] = text.split(".");

        const paise =

            BigInt(rupees) * 100n +

            BigInt(fraction.padEnd(2, "0"));

        if (paise > MAX_BALANCE) {

            throw new Error(
                "Money value exceeds supported limit."
            );

        }

        return paise;

    }


    function decimalMoney(paise) {

        const rupees = paise / 100n;

        const fraction = String(
            paise % 100n
        ).padStart(2, "0");

        return `${rupees}.${fraction}`;

    }


    function formatMoney(paise) {

        const rupees = paise / 100n;

        const fraction = String(
            paise % 100n
        ).padStart(2, "0");

        return `₹${rupees.toLocaleString("en-IN")}.${fraction}`;

    }


    function getDepositAmount() {

        try {

            const value = $("depositAmount").value.trim();

            const paise = toPaise(value);

            if (paise <= 0n || paise > MAX_AMOUNT) {

                return null;

            }

            return paise;

        } catch {

            return null;

        }

    }


    /* ==========================================
       UI HELPERS
    ========================================== */

    function setText(id, value) {

        const element = $(id);

        if (element) {

            element.textContent = String(value);

        }

    }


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


    function showToast(message, type = "info") {

        const toast = document.createElement("div");

        toast.className = `toast ${type}`;

        toast.textContent = message;

        $("toastContainer").appendChild(toast);

        setTimeout(() => toast.remove(), 4500);

    }


    function openDialog(id) {

        const dialog = $(id);

        if (dialog && !dialog.open) {

            dialog.showModal();

        }

    }


    function closeDialog(id) {

        const dialog = $(id);

        if (dialog && dialog.open) {

            dialog.close();

        }

    }


    function formatDate(value) {

        if (typeof value !== "string") {

            return "--";

        }

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {

            return "--";

        }

        return date.toLocaleString("en-IN", {

            dateStyle: "medium",

            timeStyle: "short"

        });

    }


    function accountTypeLabel(type) {

        return type === "SAVINGS"

            ? "Savings Account"

            : "Current Account";

    }


    /* ==========================================
       LOAD AUTHENTICATED PROFILE
    ========================================== */

    async function loadProfile() {

        const data = await apiRequest(API.profile);

        const user = data.user;

        if (

            data.authenticated !== true ||

            !user ||

            typeof user.fullName !== "string" ||

            user.emailVerified !== true ||

            user.termsAccepted !== true ||

            user.accountStatus !== "ACTIVE" ||

            !["USER", "ADMIN"].includes(user.role)

        ) {

            expireSession();

            throw new ApiError(
                "Account authentication required.",
                401
            );

        }

        state.user = user;

        setText("profileName", user.fullName);

        setText(

            "profileRole",

            user.role === "ADMIN"
                ? "Administrator"
                : "Customer"

        );

        const initials = user.fullName

            .trim()

            .split(/\s+/)

            .slice(0, 2)

            .map(part => part.charAt(0))

            .join("")

            .toUpperCase();

        setText("profileAvatar", initials || "U");

    }


    /* ==========================================
       LOAD BANK ACCOUNTS
    ========================================== */

    async function loadAccounts() {

        if (state.loading || state.sessionExpired) {

            return;

        }

        state.loading = true;

        state.accountsLoaded = false;

        const previousSelection =
            $("accountSelect").value;

        $("depositFields").disabled = true;

        $("reviewDepositBtn").disabled = true;

        clearMessage("pageMessage");

        try {

            const data = await apiRequest(API.accounts);

            if (!Array.isArray(data.accounts)) {

                throw new Error(
                    "Invalid account response."
                );

            }

            const accounts = [];

            const seenIds = new Set();

            for (const account of data.accounts) {

                if (

                    !Number.isSafeInteger(account.id) ||

                    account.id <= 0 ||

                    seenIds.has(account.id) ||

                    account.currency !== "INR" ||

                    !["SAVINGS", "CURRENT"]
                        .includes(account.accountType) ||

                    !["ACTIVE", "FROZEN", "CLOSED"]
                        .includes(account.accountStatus) ||

                    typeof account.maskedAccountNumber
                        !== "string"

                ) {

                    throw new Error(
                        "Invalid bank account data."
                    );

                }

                seenIds.add(account.id);

                const balancePaise = toPaise(
                    account.balance
                );

                if (

                    account.accountStatus === "ACTIVE" &&

                    account.transactionsAllowed === true

                ) {

                    accounts.push({

                        id: account.id,

                        accountType: account.accountType,

                        maskedAccountNumber:
                            account.maskedAccountNumber,

                        balancePaise

                    });

                }

            }

            state.accounts = accounts;

            state.accountsLoaded = true;

            renderAccounts(previousSelection);

        } catch (error) {

            if (state.sessionExpired) return;

            state.accounts = [];

            renderAccounts("");

            showMessage(

                "pageMessage",

                "Unable to load bank accounts. Refresh the page and try again.",

                "error"

            );

        } finally {

            state.loading = false;

            updateForm();

        }

    }


    function renderAccounts(previousSelection) {

        const select = $("accountSelect");

        select.replaceChildren();

        const placeholder = document.createElement(
            "option"
        );

        placeholder.value = "";

        placeholder.textContent =
            "Select your bank account";

        select.appendChild(placeholder);

        for (const account of state.accounts) {

            const option = document.createElement(
                "option"
            );

            option.value = String(account.id);

            option.textContent =

                `${accountTypeLabel(account.accountType)} — ` +

                account.maskedAccountNumber;

            select.appendChild(option);

        }

        if (

            state.accounts.some(account =>

                String(account.id) === previousSelection

            )

        ) {

            select.value = previousSelection;

        } else if (state.accounts.length === 1) {

            select.value = String(
                state.accounts[0].id
            );

        }

        $("noAccounts").hidden =

            !state.accountsLoaded ||

            state.accounts.length > 0;

        $("depositForm").hidden =

            state.accountsLoaded &&

            state.accounts.length === 0;

    }


    function getSelectedAccount() {

        const selectedId = $("accountSelect").value;

        return state.accounts.find(account =>

            String(account.id) === selectedId

        ) || null;

    }


    /* ==========================================
       LIVE BALANCE CALCULATION
    ========================================== */

    function updateForm() {

        const account = getSelectedAccount();

        const amount = getDepositAmount();

        const description =
            $("depositDescription").value;

        const accepted = $("depositTerms").checked;

        const busy =

            state.loading ||

            state.processing ||

            state.loggingOut ||

            state.sessionExpired ||

            state.uncertainTransaction;

        $("depositFields").disabled =

            busy ||

            !state.accountsLoaded ||

            state.accounts.length === 0;

        setText(

            "descriptionCount",

            description.length

        );

        $("accountBalanceCard").hidden = !account;

        if (account) {

            setText(

                "currentBalance",

                formatMoney(account.balancePaise)

            );

            setText(

                "selectedAccountNumber",

                account.maskedAccountNumber

            );

            setText(

                "summaryAccountType",

                accountTypeLabel(account.accountType)

            );

            setText(

                "summaryCurrentBalance",

                formatMoney(account.balancePaise)

            );

        } else {

            setText("currentBalance", "--");

            setText("selectedAccountNumber", "--");

            setText("summaryAccountType", "--");

            setText("summaryCurrentBalance", "--");

        }

        setText(

            "summaryDepositAmount",

            amount !== null
                ? formatMoney(amount)
                : "--"

        );

        const validBalance =

            account &&

            amount !== null &&

            account.balancePaise + amount <= MAX_BALANCE;

        setText(

            "summaryNewBalance",

            validBalance

                ? formatMoney(
                    account.balancePaise + amount
                )

                : "--"

        );

        $("reviewDepositBtn").disabled =

            busy ||

            !state.accountsLoaded ||

            !account ||

            amount === null ||

            !validBalance ||

            !accepted ||

            description.length > 255;

        document.querySelectorAll("[data-amount]")

            .forEach(button => {

                const selected =

                    amount !== null &&

                    toPaise(button.dataset.amount) === amount;

                button.classList.toggle(
                    "active",
                    selected
                );

                button.setAttribute(

                    "aria-pressed",

                    String(selected)

                );

            });

    }


    /* ==========================================
       GENERATE TRANSACTION REQUEST ID
    ========================================== */

    function generateRequestId() {

        if (

            !window.crypto ||

            typeof window.crypto.randomUUID !== "function"

        ) {

            throw new Error(
                "Secure request generation is unavailable."
            );

        }

        return window.crypto.randomUUID();

    }


    /* ==========================================
       REVIEW DEPOSIT
    ========================================== */

    function reviewDeposit(event) {

        event.preventDefault();

        clearMessage("depositMessage");

        if (

            state.processing ||

            state.loggingOut ||

            state.sessionExpired ||

            state.uncertainTransaction

        ) {

            return;

        }

        const account = getSelectedAccount();

        const amount = getDepositAmount();

        const description =

            $("depositDescription").value.trim() || null;

        if (

            !state.accountsLoaded ||

            !account ||

            amount === null ||

            !$("depositTerms").checked ||

            (description && description.length > 255) ||

            account.balancePaise + amount > MAX_BALANCE

        ) {

            showMessage(

                "depositMessage",

                "Please enter valid deposit details.",

                "error"

            );

            return;

        }

        try {

            state.pendingTransaction = Object.freeze({

                accountId: account.id,

                amount: decimalMoney(amount),

                description,

                idempotencyKey: generateRequestId()

            });

        } catch (error) {

            showMessage(

                "depositMessage",

                error.message,

                "error"

            );

            return;

        }

        setText(

            "reviewAccount",

            `${accountTypeLabel(account.accountType)} — ` +

            account.maskedAccountNumber

        );

        setText(

            "reviewAmount",

            formatMoney(amount)

        );

        setText(

            "reviewNewBalance",

            formatMoney(
                account.balancePaise + amount
            )

        );

        setText(

            "reviewDescription",

            description || "No description"

        );

        clearMessage("reviewMessage");

        $("confirmDepositBtn").disabled = false;

        $("cancelDepositBtn").disabled = false;

        openDialog("reviewDepositDialog");

    }


    /* ==========================================
       VALIDATE SERVER TRANSACTION RECEIPT
    ========================================== */

    function validateReceipt(transaction, request) {

        if (

            !transaction ||

            !Number.isSafeInteger(transaction.id) ||

            transaction.id <= 0 ||

            transaction.accountId !== request.accountId ||

            transaction.transactionType !== "DEPOSIT" ||

            transaction.transactionStatus !== "COMPLETED" ||

            transaction.currency !== "INR" ||

            typeof transaction.duplicateRequest !== "boolean" ||

            typeof transaction.maskedAccountNumber !== "string" ||

            typeof transaction.transactionReference !== "string" ||

            !/^NEXA-[A-F0-9]{32}$/.test(
                transaction.transactionReference
            ) ||

            !["SAVINGS", "CURRENT"]
                .includes(transaction.accountType)

        ) {

            throw new Error(
                "Transaction receipt could not be verified."
            );

        }

        const amount = toPaise(transaction.amount);

        const previous = toPaise(
            transaction.previousBalance
        );

        const updated = toPaise(
            transaction.updatedBalance
        );

        if (

            amount !== toPaise(request.amount) ||

            previous + amount !== updated

        ) {

            throw new Error(
                "Transaction receipt balance is inconsistent."
            );

        }

        return transaction;

    }


    /* ==========================================
       CONFIRM DEPOSIT
    ========================================== */

    async function confirmDeposit() {

        if (

            state.processing ||

            state.loggingOut ||

            state.sessionExpired ||

            !state.pendingTransaction

        ) {

            return;

        }

        const request = state.pendingTransaction;

        state.processing = true;

        $("confirmDepositBtn").disabled = true;

        $("cancelDepositBtn").disabled = true;

        $("confirmDepositBtn").setAttribute(
            "aria-busy",
            "true"
        );

        clearMessage("reviewMessage");

        updateForm();

        try {

            const data = await securePost(

                API.deposit,

                request

            );

            const transaction = validateReceipt(

                data.transaction,

                request

            );

            state.receipt = transaction;

            state.pendingTransaction = null;

            state.uncertainTransaction = false;

            closeDialog("reviewDepositDialog");

            $("depositForm").reset();

            showReceipt(transaction);

            showToast(

                transaction.duplicateRequest

                    ? "Existing deposit receipt recovered."

                    : "Deposit completed successfully.",

                "success"

            );

            await Promise.allSettled([

                loadAccounts(),

                loadRecentDeposits()

            ]);

        } catch (error) {

            if (state.sessionExpired) return;

            const knownRejection =

                error instanceof ApiError &&

                [

                    "INVALID_REQUEST",

                    "INVALID_TRANSACTION",

                    "ACCOUNT_NOT_FOUND",

                    "ACCOUNT_RESTRICTED",

                    "ACCESS_DENIED"

                ].includes(error.code);

            if (

                knownRejection &&

                !state.uncertainTransaction

            ) {

                state.pendingTransaction = null;

                closeDialog("reviewDepositDialog");

                showMessage(

                    "depositMessage",

                    error.message,

                    "error"

                );

                await loadAccounts();

            } else {

                // The server may have committed the deposit.
                // Keep the same request ID for safe retry.

                state.uncertainTransaction = true;

                showMessage(

                    "reviewMessage",

                    "Deposit status could not be confirmed. " +

                    "Retry using this same request. " +

                    "Do not create a new deposit until " +

                    "the previous transaction is resolved.",

                    "warning"

                );

                $("confirmDepositBtn").textContent =
                    "Retry Same Request";

                $("confirmDepositBtn").disabled = false;

                $("cancelDepositBtn").disabled = true;

            }

        } finally {

            state.processing = false;

            $("confirmDepositBtn").removeAttribute(
                "aria-busy"
            );

            if (

                state.pendingTransaction &&

                !state.sessionExpired

            ) {

                $("confirmDepositBtn").disabled = false;

            }

            if (!state.uncertainTransaction) {

                $("confirmDepositBtn").textContent =
                    "Confirm Deposit";

                $("cancelDepositBtn").disabled = false;

            }

            updateForm();

        }

    }


    /* ==========================================
       TRANSACTION RECEIPT
    ========================================== */

    function showReceipt(transaction) {

        setText(

            "receiptAmount",

            formatMoney(
                toPaise(transaction.amount)
            )

        );

        setText(

            "receiptReference",

            transaction.transactionReference

        );

        setText(

            "receiptAccount",

            `${accountTypeLabel(transaction.accountType)} — ` +

            transaction.maskedAccountNumber

        );

        setText(

            "receiptBalance",

            formatMoney(
                toPaise(transaction.updatedBalance)
            )

        );

        setText(

            "receiptDate",

            formatDate(transaction.createdAt)

        );

        setText("receiptStatus", "COMPLETED");

        $("copyReferenceBtn").disabled = false;

        openDialog("depositSuccessDialog");

    }


    function clearReceipt() {

        state.receipt = null;

        [

            "receiptAmount",

            "receiptReference",

            "receiptAccount",

            "receiptBalance",

            "receiptDate",

            "receiptStatus"

        ].forEach(id => setText(id, "--"));

        $("copyReferenceBtn").disabled = true;

    }


    async function copyReference() {

        if (!state.receipt) return;

        try {

            await navigator.clipboard.writeText(

                state.receipt.transactionReference

            );

            showToast(

                "Transaction reference copied.",

                "success"

            );

        } catch {

            showToast(

                "Unable to copy reference. Please copy it manually.",

                "warning"

            );

        }

    }


    /* ==========================================
       RECENT DEPOSITS
    ========================================== */

    function historyMessage(message) {

        const body = $("recentDepositsBody");

        body.replaceChildren();

        const row = document.createElement("tr");

        const cell = document.createElement("td");

        cell.colSpan = 5;

        cell.textContent = message;

        row.appendChild(cell);

        body.appendChild(row);

    }


    function appendCell(row, value, className = "") {

        const cell = document.createElement("td");

        cell.textContent = value;

        if (className) {

            cell.className = className;

        }

        row.appendChild(cell);

        return cell;

    }


    async function loadRecentDeposits() {

        if (

            state.historyLoading ||

            state.sessionExpired

        ) {

            return;

        }

        state.historyLoading = true;

        $("refreshDepositsBtn").disabled = true;

        $("refreshDepositsBtn").setAttribute(
            "aria-busy",
            "true"
        );

        historyMessage("Loading recent deposits...");

        try {

            const data = await apiRequest(API.history);

            if (!Array.isArray(data.transactions)) {

                throw new Error(
                    "Invalid transaction history."
                );

            }

            if (data.transactions.length === 0) {

                historyMessage(
                    "No completed deposits yet."
                );

                return;

            }

            const fragment =
                document.createDocumentFragment();

            for (const transaction of data.transactions) {

                if (

                    transaction.transactionType !== "DEPOSIT" ||

                    transaction.transactionStatus !== "COMPLETED" ||

                    transaction.currency !== "INR" ||

                    typeof transaction.transactionReference !== "string" ||

                    typeof transaction.maskedAccountNumber !== "string"

                ) {

                    throw new Error(
                        "Invalid transaction record."
                    );

                }

                const row = document.createElement("tr");

                appendCell(

                    row,

                    transaction.transactionReference,

                    "transaction-reference"

                );

                appendCell(

                    row,

                    transaction.maskedAccountNumber

                );

                appendCell(

                    row,

                    "+" + formatMoney(
                        toPaise(transaction.amount)
                    ),

                    "transaction-amount"

                );

                appendCell(

                    row,

                    formatDate(transaction.createdAt)

                );

                const statusCell =
                    document.createElement("td");

                const badge =
                    document.createElement("span");

                badge.className = "status-completed";

                badge.textContent = "Completed";

                statusCell.appendChild(badge);

                row.appendChild(statusCell);

                fragment.appendChild(row);

            }

            $("recentDepositsBody").replaceChildren(
                fragment
            );

        } catch {

            if (!state.sessionExpired) {

                historyMessage(
                    "Unable to load recent deposits."
                );

            }

        } finally {

            state.historyLoading = false;

            $("refreshDepositsBtn").disabled = false;

            $("refreshDepositsBtn").removeAttribute(
                "aria-busy"
            );

        }

    }


    /* ==========================================
       SIDEBAR NAVIGATION
    ========================================== */

    function setSidebar(open) {

        $("sidebar").classList.toggle(
            "open",
            open
        );

        $("sidebarOverlay").hidden = !open;

        document.body.classList.toggle(
            "sidebar-open",
            open
        );

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            String(open)

        );

    }


    /* ==========================================
       CLEAR PRIVATE BANKING DATA
    ========================================== */

    function clearPrivateData() {

        state.generation++;

        for (const controller of activeRequests) {

            controller.abort();

        }

        activeRequests.clear();

        state.user = null;

        state.accounts = [];

        state.accountsLoaded = false;

        state.pendingTransaction = null;

        state.uncertainTransaction = false;

        $("depositForm").reset();

        $("accountSelect").replaceChildren();

        $("depositFields").disabled = true;

        $("reviewDepositBtn").disabled = true;

        $("accountBalanceCard").hidden = true;

        [

            "profileName",

            "profileRole",

            "profileAvatar",

            "currentBalance",

            "selectedAccountNumber",

            "summaryAccountType",

            "summaryCurrentBalance",

            "summaryDepositAmount",

            "summaryNewBalance",

            "reviewAccount",

            "reviewAmount",

            "reviewNewBalance",

            "reviewDescription"

        ].forEach(id => setText(id, "--"));

        clearReceipt();

        $("recentDepositsBody").replaceChildren();

        $("toastContainer").replaceChildren();

        [

            "pageMessage",

            "depositMessage",

            "reviewMessage",

            "logoutMessage"

        ].forEach(clearMessage);

        [

            "reviewDepositDialog",

            "depositSuccessDialog",

            "logoutDialog"

        ].forEach(closeDialog);

        setSidebar(false);

        $("depositApp").hidden = true;

    }


    /* ==========================================
       SESSION EXPIRATION
    ========================================== */

    function expireSession() {

        if (state.sessionExpired) return;

        const unresolved =

            state.processing ||

            state.uncertainTransaction;

        state.sessionExpired = true;

        clearPrivateData();

        $("pageLoader").hidden = true;

        if (unresolved) {

            const message =

                $("sessionExpiredDialog")

                    .querySelector(".modal-content > p");

            message.textContent =

                "Your session has expired. Log in again " +

                "and check transaction history before " +

                "attempting another deposit.";

        }

        openDialog("sessionExpiredDialog");

    }


    /* ==========================================
       SECURE LOGOUT
    ========================================== */

    async function logout() {

        if (

            state.loggingOut ||

            state.processing ||

            state.uncertainTransaction

        ) {

            return;

        }

        state.loggingOut = true;

        $("confirmLogoutBtn").disabled = true;

        $("cancelLogoutBtn").disabled = true;

        clearMessage("logoutMessage");

        updateForm();

        try {

            await securePost(API.logout, {});

            state.sessionExpired = true;

            clearPrivateData();

            window.location.replace("/login.html");

        } catch (error) {

            if (state.sessionExpired) return;

            showMessage(

                "logoutMessage",

                "Logout could not be confirmed. Please try again.",

                "error"

            );

        } finally {

            state.loggingOut = false;

            $("confirmLogoutBtn").disabled = false;

            $("cancelLogoutBtn").disabled = false;

            updateForm();

        }

    }


    /* ==========================================
       EVENT LISTENERS
    ========================================== */

    $("depositForm").addEventListener(

        "submit",

        reviewDeposit

    );


    $("accountSelect").addEventListener(

        "change",

        updateForm

    );


    $("depositAmount").addEventListener(

        "input",

        () => {

            clearMessage("depositMessage");

            updateForm();

        }

    );


    $("depositDescription").addEventListener(

        "input",

        updateForm

    );


    $("depositTerms").addEventListener(

        "change",

        updateForm

    );


    document.querySelectorAll("[data-amount]")

        .forEach(button => {

            button.addEventListener("click", () => {

                if (

                    state.processing ||

                    state.uncertainTransaction

                ) {

                    return;

                }

                $("depositAmount").value =
                    button.dataset.amount;

                clearMessage("depositMessage");

                updateForm();

            });

        });


    $("confirmDepositBtn").addEventListener(

        "click",

        confirmDeposit

    );


    $("cancelDepositBtn").addEventListener(

        "click",

        () => {

            if (

                state.processing ||

                state.uncertainTransaction

            ) {

                return;

            }

            state.pendingTransaction = null;

            closeDialog("reviewDepositDialog");

        }

    );


    $("reviewDepositDialog").addEventListener(

        "cancel",

        event => {

            if (

                state.processing ||

                state.uncertainTransaction

            ) {

                event.preventDefault();

            } else {

                state.pendingTransaction = null;

            }

        }

    );


    $("doneDepositBtn").addEventListener(

        "click",

        () => closeDialog("depositSuccessDialog")

    );


    $("depositSuccessDialog").addEventListener(

        "close",

        clearReceipt

    );


    $("copyReferenceBtn").addEventListener(

        "click",

        copyReference

    );


    $("refreshDepositsBtn").addEventListener(

        "click",

        loadRecentDeposits

    );


    $("menuToggleBtn").addEventListener(

        "click",

        () => setSidebar(

            !$("sidebar").classList.contains("open")

        )

    );


    $("sidebarOverlay").addEventListener(

        "click",

        () => setSidebar(false)

    );


    $("logoutBtn").addEventListener(

        "click",

        () => {

            if (

                state.processing ||

                state.uncertainTransaction

            ) {

                return;

            }

            setSidebar(false);

            clearMessage("logoutMessage");

            openDialog("logoutDialog");

        }

    );


    $("cancelLogoutBtn").addEventListener(

        "click",

        () => {

            if (!state.loggingOut) {

                closeDialog("logoutDialog");

            }

        }

    );


    $("confirmLogoutBtn").addEventListener(

        "click",

        logout

    );


    $("logoutDialog").addEventListener(

        "cancel",

        event => {

            if (state.loggingOut) {

                event.preventDefault();

            }

        }

    );


    $("sessionExpiredDialog").addEventListener(

        "cancel",

        event => event.preventDefault()

    );


    window.addEventListener("resize", () => {

        if (window.innerWidth > 900) {

            setSidebar(false);

        }

    });


    window.addEventListener("beforeunload", event => {

        if (

            state.processing ||

            state.uncertainTransaction

        ) {

            event.preventDefault();

            event.returnValue = "";

        }

    });


    window.addEventListener("pagehide", () => {

        state.sessionExpired = true;

        clearPrivateData();

    });


    window.addEventListener("pageshow", event => {

        if (event.persisted) {

            window.location.reload();

        }

    });


    document.addEventListener(

        "visibilitychange",

        async () => {

            if (

                document.visibilityState !== "visible" ||

                !state.user ||

                state.sessionExpired ||

                state.processing ||

                state.loggingOut ||

                state.loading ||

                state.uncertainTransaction ||

                $("reviewDepositDialog").open ||

                $("depositSuccessDialog").open ||

                $("logoutDialog").open

            ) {

                return;

            }

            try {

                await loadProfile();

                await Promise.allSettled([

                    loadAccounts(),

                    loadRecentDeposits()

                ]);

            } catch {

                if (!state.sessionExpired) {

                    state.accountsLoaded = false;

                    updateForm();

                    showMessage(

                        "pageMessage",

                        "Unable to verify your banking session. Refresh the page.",

                        "warning"

                    );

                }

            }

        }

    );


    /* ==========================================
       APPLICATION INITIALIZATION
    ========================================== */

    async function initialize() {

        $("depositFields").disabled = true;

        $("reviewDepositBtn").disabled = true;

        try {

            await loadProfile();

            if (state.sessionExpired) return;

            $("pageLoader").hidden = true;

            $("depositApp").hidden = false;

            await Promise.allSettled([

                loadAccounts(),

                loadRecentDeposits()

            ]);

            updateForm();

        } catch {

            if (state.sessionExpired) return;

            $("depositApp").hidden = true;

            $("pageLoader").hidden = false;

            const loader = $("pageLoader");

            loader.replaceChildren();

            const heading = document.createElement("h2");

            heading.textContent = "Connection Unavailable";

            const message = document.createElement("p");

            message.textContent =

                "Unable to establish a secure banking connection.";

            const retry = document.createElement("button");

            retry.type = "button";

            retry.className = "primary-button";

            retry.textContent = "Try Again";

            retry.addEventListener(

                "click",

                () => window.location.reload()

            );

            const login = document.createElement("a");

            login.href = "/login.html";

            login.className = "secondary-button";

            login.textContent = "Return to Login";

            loader.append(

                heading,

                message,

                retry,

                login

            );

        }

    }

    initialize();

});

/* ==========================================
   END OF DEPOSIT.JS
========================================== */
