"use strict";

/* ==========================================
   NEXA BANK - ACCOUNT MANAGEMENT SYSTEM
   Version 4.0
   Account-wise Deposit & Withdrawal
   ========================================== */

document.addEventListener("DOMContentLoaded", () => {

    const API = Object.freeze({
        PROFILE: "/api/user/me",
        ACCOUNTS: "/api/accounts",
        CREATE_ACCOUNT: "/api/accounts/create",
        CSRF: "/api/auth/csrf",
        LOGOUT: "/api/auth/logout"
    });

    const state = {
        user: null,
        accounts: [],
        accountsLoaded: false,
        loading: false,
        refreshing: false,
        creating: false,
        loggingOut: false,
        sessionEnded: false,
        selectedAccount: null,
        detailsRequest: 0,
        generation: 0
    };

    const activeRequests = new Set();

    const $ = id => document.getElementById(id);

    const createButtons = [
        $("openCreateAccountBtn"),
        $("createAccountBtn"),
        $("emptyCreateAccountBtn")
    ];

    const createForm = $("createAccountForm");
    const createDialog = $("createAccountDialog");
    const detailsDialog = $("accountDetailsDialog");
    const logoutDialog = $("logoutDialog");

    const accountTypeInputs = Array.from(
        createForm.querySelectorAll(
            'input[name="accountType"]'
        )
    );

    /* ==========================================
       1. COMMON HELPERS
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

    /* ==========================================
       2. MONEY VALIDATION
       ========================================== */

    function toPaise(amount) {

        if (
            typeof amount !== "number" &&
            typeof amount !== "string"
        ) {
            return null;
        }

        if (
            typeof amount === "number" &&
            (
                !Number.isFinite(amount) ||
                amount < 0 ||
                amount >= 2 ** 46
            )
        ) {
            return null;
        }

        const text = String(amount).trim();

        if (!/^\d{1,17}(\.\d{1,2})?$/.test(text)) {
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

        return "₹" +
            new Intl.NumberFormat("en-IN").format(rupees) +
            "." +
            fraction;
    }

    function formatMoney(amount) {

        return formatPaise(toPaise(amount));
    }

    function formatDate(value) {

        if (!value) return "--";

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {
            return "--";
        }

        return new Intl.DateTimeFormat("en-IN", {
            dateStyle: "medium",
            timeStyle: "short"
        }).format(date);
    }

    function formatAccountType(type) {

        if (type === "SAVINGS") {
            return "Savings Account";
        }

        if (type === "CURRENT") {
            return "Current Account";
        }

        return "Unknown Account";
    }

    /* ==========================================
       3. TOAST NOTIFICATIONS
       ========================================== */

    function showToast(message, type = "success") {

        if (state.sessionEnded) return;

        const container = $("toastContainer");

        if (!container) return;

        const toast = document.createElement("div");

        toast.className = `toast ${type}`;

        toast.textContent = message;

        while (container.children.length >= 4) {
            container.firstElementChild.remove();
        }

        container.appendChild(toast);

        window.setTimeout(() => {
            toast.remove();
        }, 5000);
    }

    /* ==========================================
       4. API ERROR CLASS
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
       5. SECURE API REQUEST
       ========================================== */

    async function apiRequest(url, options = {}) {

        if (state.sessionEnded) {
            throw new ApiError("Session ended.", 401);
        }

        const generation = state.generation;

        const controller = new AbortController();

        activeRequests.add(controller);

        const timeout = window.setTimeout(() => {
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

            if (
                state.sessionEnded ||
                generation !== state.generation
            ) {
                throw new ApiError("Request cancelled.");
            }

            if (response.status === 401) {

                endSession();

                throw new ApiError(
                    "Your session has expired.",
                    401
                );
            }

            const contentType =
                response.headers.get("content-type") || "";

            let data = null;

            if (contentType.includes("application/json")) {

                data = await response.json();
            }

            if (
                state.sessionEnded ||
                generation !== state.generation
            ) {
                throw new ApiError("Request cancelled.");
            }

            if (!response.ok) {

                const fallbackMessages = {

                    400: "Invalid request.",

                    403: "Access denied. Please login again.",

                    404: "Account not found.",

                    409: "Account operation conflict.",

                    429: "Too many requests. Please wait.",

                    500: "An internal server error occurred.",

                    503: "Banking service temporarily unavailable."
                };

                throw new ApiError(

                    fallbackMessages[response.status] ||
                    "Request failed.",

                    response.status,

                    data?.errorCode || ""
                );
            }

            if (!data || data.success !== true) {

                throw new ApiError(
                    "Invalid server response.",
                    response.status
                );
            }

            return data;

        } catch (error) {

            if (error.name === "AbortError") {

                throw new ApiError(
                    "Request timed out. Refresh and check the result."
                );
            }

            if (error instanceof ApiError) {
                throw error;
            }

            throw new ApiError(
                "Unable to connect to NEXA BANK."
            );

        } finally {

            window.clearTimeout(timeout);

            activeRequests.delete(controller);
        }
    }

    /* ==========================================
       6. CSRF PROTECTION
       ========================================== */

    async function getCsrfToken() {

        const data = await apiRequest(API.CSRF);

        if (
            typeof data.token !== "string" ||
            !data.token.trim() ||
            typeof data.headerName !== "string" ||
            data.headerName.toLowerCase() !== "x-csrf-token"
        ) {

            throw new ApiError(
                "Unable to initialize secure request."
            );
        }

        return {
            headerName: data.headerName,
            token: data.token
        };
    }

    async function securePost(url, body) {

        const generation = state.generation;

        const csrf = await getCsrfToken();

        if (
            state.sessionEnded ||
            generation !== state.generation
        ) {

            throw new ApiError("Request cancelled.");
        }

        const options = {

            method: "POST",

            headers: {
                [csrf.headerName]: csrf.token
            }
        };

        if (body !== undefined) {

            options.headers["Content-Type"] =
                "application/json";

            options.body = JSON.stringify(body);
        }

        return apiRequest(url, options);
    }

    /* ==========================================
       7. ACCOUNT VALIDATION
       ========================================== */

    function isValidAccount(account) {

        return Boolean(

            account &&

            Number.isSafeInteger(account.id) &&

            account.id > 0 &&

            ["SAVINGS", "CURRENT"].includes(
                account.accountType
            ) &&

            ["ACTIVE", "FROZEN", "CLOSED"].includes(
                account.accountStatus
            ) &&

            account.currency === "INR" &&

            typeof account.transactionsAllowed === "boolean" &&

            typeof account.maskedAccountNumber === "string" &&

            /^XXXX XXXX \d{4}$/.test(
                account.maskedAccountNumber
            ) &&

            toPaise(account.balance) !== null
        );
    }

    /* ==========================================
       8. TRANSACTION ELIGIBILITY
       ========================================== */

    function canDeposit(account) {

        return Boolean(

            isValidAccount(account) &&

            account.accountStatus === "ACTIVE" &&

            account.transactionsAllowed === true
        );
    }

    function canWithdraw(account) {

        return Boolean(

            canDeposit(account) &&

            toPaise(account.balance) > 0n
        );
    }

    function getRestrictionMessage(account) {

        if (account.accountStatus === "FROZEN") {

            return "This account is frozen. Transactions are restricted.";
        }

        if (account.accountStatus === "CLOSED") {

            return "This account is closed. Transactions are unavailable.";
        }

        if (!canDeposit(account)) {

            return "Transactions are unavailable for this account.";
        }

        if (!canWithdraw(account)) {

            return "Deposit money before making a withdrawal.";
        }

        return "";
    }

    function bankingReady() {

        return Boolean(

            state.user &&

            state.accountsLoaded &&

            !state.loading &&

            !state.refreshing &&

            !state.creating &&

            !state.loggingOut &&

            !state.sessionEnded
        );
    }

    /* ==========================================
       9. ACCOUNT TRANSACTION NAVIGATION
       ========================================== */

    function navigateToTransaction(accountId, action) {

        if (!bankingReady()) {

            showToast(
                "Please wait for account verification.",
                "warning"
            );

            return;
        }

        if (!["deposit", "withdraw"].includes(action)) {
            return;
        }

        if (
            !Number.isSafeInteger(accountId) ||
            accountId <= 0
        ) {

            showToast(
                "Invalid account selection.",
                "error"
            );

            return;
        }

        const account = state.accounts.find(
            item => item.id === accountId
        );

        if (!account) {

            showToast(
                "Account not available.",
                "error"
            );

            return;
        }

        const eligible = action === "deposit"

            ? canDeposit(account)

            : canWithdraw(account);

        if (!eligible) {

            showToast(

                getRestrictionMessage(account) ||
                "Transaction not permitted.",

                "warning"
            );

            return;
        }

        if (
            state.selectedAccount?.id === accountId
        ) {

            const detailsEligible = action === "deposit"

                ? canDeposit(state.selectedAccount)

                : canWithdraw(state.selectedAccount);

            if (!detailsEligible) {

                showToast(
                    "Account status has changed. Refresh your accounts.",
                    "warning"
                );

                return;
            }
        }

        const path = action === "deposit"

            ? "/deposit.html"

            : "/withdraw.html";

        const query = new URLSearchParams({

            accountId: String(accountId)
        });

        window.location.assign(
            `${path}?${query.toString()}`
        );
    }

    /* ==========================================
       10. UPDATE TRANSACTION BUTTONS
       ========================================== */

    function updateTransactionButtons() {

        const ready = bankingReady();

        const cards = $("accountsGrid")
            .querySelectorAll(".bank-account-card");

        cards.forEach(card => {

            const accountId = Number(
                card.dataset.accountId
            );

            const account = state.accounts.find(
                item => item.id === accountId
            );

            const depositButton = card.querySelector(
                '[data-action="deposit"]'
            );

            const withdrawButton = card.querySelector(
                '[data-action="withdraw"]'
            );

            const detailsButton = card.querySelector(
                '[data-action="details"]'
            );

            if (depositButton) {

                depositButton.disabled =
                    !ready || !canDeposit(account);
            }

            if (withdrawButton) {

                withdrawButton.disabled =
                    !ready || !canWithdraw(account);
            }

            if (detailsButton) {

                detailsButton.disabled =
                    !ready || !account;
            }
        });

        const selected = state.selectedAccount;

        const listedAccount = selected

            ? state.accounts.find(
                item => item.id === selected.id
            )

            : null;

        setDisabled(

            "detailDepositBtn",

            !ready ||
            !canDeposit(selected) ||
            !canDeposit(listedAccount)
        );

        setDisabled(

            "detailWithdrawBtn",

            !ready ||
            !canWithdraw(selected) ||
            !canWithdraw(listedAccount)
        );

        const depositAvailable =

            ready &&
            state.accounts.some(canDeposit);

        const withdrawalAvailable =

            ready &&
            state.accounts.some(canWithdraw);

        const links = [

            ["depositNavLink", depositAvailable],

            ["withdrawNavLink", withdrawalAvailable]
        ];

        links.forEach(([id, available]) => {

            const link = $(id);

            if (!link) return;

            if (available) {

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

    /* ==========================================
       11. SESSION MANAGEMENT
       ========================================== */

    function clearSensitiveData() {

        state.generation++;

        activeRequests.forEach(
            controller => controller.abort()
        );

        activeRequests.clear();

        state.user = null;
        state.accounts = [];
        state.accountsLoaded = false;
        state.selectedAccount = null;

        state.detailsRequest++;

        $("accountsGrid").replaceChildren();

        $("toastContainer").replaceChildren();

        setText("profileName", "--");
        setText("profileRole", "--");

        setText("totalBalance", "--");
        setText("totalAccounts", "--");
        setText("activeAccounts", "--");
        setText("frozenAccounts", "--");

        setHidden("adminNavigation", true);

        clearMessage("pageMessage");
        clearMessage("createAccountMessage");
        clearMessage("logoutMessage");

        clearAccountDetails();

        createForm.reset();

        updateCreateButtons();
    }

    function endSession() {

        if (state.sessionEnded) return;

        state.sessionEnded = true;

        clearSensitiveData();

        for (const dialog of [

            createDialog,
            detailsDialog,
            logoutDialog

        ]) {

            if (dialog.open) {
                dialog.close();
            }
        }

        setHidden("accountsApp", true);

        window.location.replace("/login.html");
    }

    /* ==========================================
       12. LOAD USER PROFILE
       ========================================== */

    async function loadProfile() {

        const data = await apiRequest(API.PROFILE);

        const user = data.user;

        if (

            data.authenticated !== true ||

            !user ||

            typeof user.fullName !== "string" ||

            !user.fullName.trim() ||

            user.emailVerified !== true ||

            user.termsAccepted !== true ||

            user.accountStatus !== "ACTIVE" ||

            !["USER", "ADMIN"].includes(user.role)

        ) {

            endSession();

            return false;
        }

        state.user = user;

        setText("profileName", user.fullName);

        setText(

            "profileRole",

            user.role === "ADMIN"

                ? "Administrator"

                : "Customer"
        );

        setHidden(

            "adminNavigation",

            user.role !== "ADMIN"
        );

        return true;
    }

    /* ==========================================
       13. ACCOUNT TYPE AVAILABILITY
       ========================================== */

    function getAvailableAccountTypes() {

        if (!state.accountsLoaded) return [];

        if (state.accounts.length >= 2) return [];

        const existingTypes = new Set(

            state.accounts.map(
                account => account.accountType
            )
        );

        return ["SAVINGS", "CURRENT"].filter(

            type => !existingTypes.has(type)
        );
    }

    function updateCreateButtons() {

        const disabled =

            !bankingReady() ||

            getAvailableAccountTypes().length === 0;

        for (const button of createButtons) {

            button.disabled = disabled;
        }

        updateCreateForm();

        updateTransactionButtons();
    }

    /* ==========================================
       14. ACCOUNT SUMMARY
       ========================================== */

    function renderAccountSummary() {

        const totalBalance = state.accounts

            .filter(
                account => account.accountStatus !== "CLOSED"
            )

            .reduce(

                (sum, account) =>
                    sum + toPaise(account.balance),

                0n
            );

        const activeAccounts = state.accounts.filter(

            account => account.accountStatus === "ACTIVE"

        ).length;

        const frozenAccounts = state.accounts.filter(

            account => account.accountStatus === "FROZEN"

        ).length;

        setText(
            "totalBalance",
            formatPaise(totalBalance)
        );

        setText(
            "totalAccounts",
            state.accounts.length
        );

        setText(
            "activeAccounts",
            activeAccounts
        );

        setText(
            "frozenAccounts",
            frozenAccounts
        );
    }

    /* ==========================================
       15. LOAD ACCOUNT DATA
       ========================================== */

    async function loadAccounts() {

        if (

            state.loading ||

            state.sessionEnded ||

            state.loggingOut ||

            !state.user

        ) return false;

        state.loading = true;

        state.accountsLoaded = false;

        state.accounts = [];

        state.detailsRequest++;

        if (detailsDialog.open) {
            detailsDialog.close();
        }

        clearAccountDetails();

        updateCreateButtons();

        clearMessage("pageMessage");

        setHidden("accountsLoading", false);

        setHidden("emptyState", true);

        $("accountsGrid").replaceChildren();

        setDisabled("refreshBtn", true);

        setText("totalBalance", "--");
        setText("totalAccounts", "--");
        setText("activeAccounts", "--");
        setText("frozenAccounts", "--");

        try {

            const data = await apiRequest(API.ACCOUNTS);

            if (state.sessionEnded) return false;

            if (

                !Array.isArray(data.accounts) ||

                data.accounts.length > 2 ||

                !data.accounts.every(isValidAccount)

            ) {

                throw new ApiError(
                    "Invalid account data."
                );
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

                throw new ApiError(
                    "Inconsistent account information."
                );
            }

            state.accounts = data.accounts;

            state.accountsLoaded = true;

            renderAccounts();

            renderAccountSummary();

            if (

                state.accounts.length > 0 &&

                !state.accounts.some(canDeposit)

            ) {

                showMessage(

                    "pageMessage",

                    "No eligible active account is available for transactions.",

                    "warning"
                );
            }

            return true;

        } catch (error) {

            state.accounts = [];

            state.accountsLoaded = false;

            $("accountsGrid").replaceChildren();

            setText("totalBalance", "--");
            setText("totalAccounts", "--");
            setText("activeAccounts", "--");
            setText("frozenAccounts", "--");

            if (!state.sessionEnded) {

                showMessage(

                    "pageMessage",

                    error.message,

                    "error"
                );
            }

            return false;

        } finally {

            state.loading = false;

            setHidden("accountsLoading", true);

            setDisabled(

                "refreshBtn",

                state.sessionEnded ||
                state.loggingOut ||
                state.creating ||
                state.refreshing
            );

            updateCreateButtons();
        }
    }

    /* ==========================================
       16. RENDER ACCOUNT CARDS
       ========================================== */

    function renderAccounts() {

        const grid = $("accountsGrid");

        grid.replaceChildren();

        setHidden(

            "emptyState",

            state.accounts.length !== 0
        );

        for (const account of state.accounts) {

            const fragment = $("accountCardTemplate")
                .content.cloneNode(true);

            const card = fragment.querySelector(
                ".bank-account-card"
            );

            card.dataset.accountId = String(account.id);

            function field(name, value) {

                const element = fragment.querySelector(
                    `[data-field="${name}"]`
                );

                if (element) {

                    element.textContent =
                        String(value ?? "--");
                }
            }

            field(

                "accountType",

                formatAccountType(account.accountType)
            );

            field(

                "balance",

                formatMoney(account.balance)
            );

            field(

                "accountNumber",

                account.maskedAccountNumber
            );

            field(

                "holderName",

                account.accountHolderName
            );

            field(

                "ifscCode",

                account.ifscCode
            );

            field(

                "status",

                account.accountStatus
            );

            const statusElement = fragment.querySelector(
                '[data-field="status"]'
            );

            statusElement.classList.add(

                `status-${account.accountStatus.toLowerCase()}`
            );

            const detailsButton = fragment.querySelector(
                '[data-action="details"]'
            );

            const depositButton = fragment.querySelector(
                '[data-action="deposit"]'
            );

            const withdrawButton = fragment.querySelector(
                '[data-action="withdraw"]'
            );

            const historyButton = fragment.querySelector(
                '[data-action="transactions"]'
            );

            detailsButton.disabled = true;

            detailsButton.addEventListener("click", () => {

                openAccountDetails(account.id);
            });

            if (depositButton) {

                depositButton.disabled = true;

                depositButton.addEventListener("click", () => {

                    navigateToTransaction(
                        account.id,
                        "deposit"
                    );
                });
            }

            if (withdrawButton) {

                withdrawButton.disabled = true;

                withdrawButton.addEventListener("click", () => {

                    navigateToTransaction(
                        account.id,
                        "withdraw"
                    );
                });
            }

            if (historyButton) {

                historyButton.disabled = true;
            }

            const restriction = fragment.querySelector(
                '[data-field="transactionRestriction"]'
            );

            const restrictionMessage =
                getRestrictionMessage(account);

            if (restriction) {

                restriction.textContent =
                    restrictionMessage;

                restriction.hidden =
                    !restrictionMessage;
            }

            grid.appendChild(fragment);
        }

        updateTransactionButtons();
    }

    /* ==========================================
       17. CREATE ACCOUNT DIALOG
       ========================================== */

    function openCreateAccountDialog() {

        if (!bankingReady()) return;

        const availableTypes =
            getAvailableAccountTypes();

        if (availableTypes.length === 0) {

            showToast(

                "Maximum account limit reached.",

                "warning"
            );

            return;
        }

        createForm.reset();

        clearMessage("createAccountMessage");

        for (const input of accountTypeInputs) {

            input.disabled =
                !availableTypes.includes(input.value);
        }

        if (availableTypes.length === 1) {

            const input = accountTypeInputs.find(

                item => item.value === availableTypes[0]
            );

            if (input) {
                input.checked = true;
            }
        }

        updateCreateForm();

        if (!createDialog.open) {

            createDialog.showModal();
        }
    }

    function updateCreateForm() {

        const selected = accountTypeInputs.find(

            input => input.checked && !input.disabled
        );

        setDisabled(

            "submitCreateAccountBtn",

            !bankingReady() ||

            !selected ||

            !getAvailableAccountTypes().includes(
                selected?.value
            ) ||

            !$("accountTerms").checked
        );
    }

    function closeCreateAccountDialog() {

        if (state.creating) return;

        if (createDialog.open) {

            createDialog.close();
        }

        createForm.reset();

        clearMessage("createAccountMessage");

        updateCreateForm();
    }

    /* ==========================================
       18. CREATE NEW BANK ACCOUNT
       ========================================== */

    async function createAccount(event) {

        event.preventDefault();

        if (!bankingReady()) return;

        const selected = accountTypeInputs.find(

            input => input.checked && !input.disabled
        );

        if (

            !selected ||

            !getAvailableAccountTypes().includes(
                selected.value
            ) ||

            !$("accountTerms").checked

        ) {

            showMessage(

                "createAccountMessage",

                "Select an available account type and accept the simulation terms.",

                "error"
            );

            return;
        }

        const accountType = selected.value;

        state.creating = true;

        updateCreateButtons();

        setDisabled("refreshBtn", true);
        setDisabled("logoutBtn", true);

        setDisabled("cancelCreateAccountBtn", true);
        setDisabled("closeCreateDialogBtn", true);

        setDisabled("accountTerms", true);

        accountTypeInputs.forEach(input => {

            input.disabled = true;
        });

        showMessage(

            "createAccountMessage",

            "Creating your bank account securely...",

            "info"
        );

        try {

            await securePost(

                API.CREATE_ACCOUNT,

                { accountType }
            );

            if (state.sessionEnded) return;

            if (createDialog.open) {

                createDialog.close();
            }

            createForm.reset();

            const refreshed = await loadAccounts();

            if (!state.sessionEnded) {

                showToast(

                    refreshed

                        ? "Bank account created successfully!"

                        : "Account created. Refresh to view your account.",

                    "success"
                );
            }

        } catch (error) {

            if (state.sessionEnded) return;

            // A timed-out request may already
            // have committed on the server.

            const refreshed = await loadAccounts();

            if (state.sessionEnded) return;

            const accountExists =

                refreshed &&

                state.accounts.some(
                    account => account.accountType === accountType
                );

            if (accountExists) {

                if (createDialog.open) {

                    createDialog.close();
                }

                createForm.reset();

                showToast(

                    "The requested account is now available.",

                    "info"
                );

            } else {

                showMessage(

                    "createAccountMessage",

                    error.message +
                    " Check your account list before retrying.",

                    "error"
                );
            }

        } finally {

            state.creating = false;

            setDisabled(

                "logoutBtn",

                state.sessionEnded
            );

            setDisabled(

                "refreshBtn",

                state.sessionEnded ||
                state.loading ||
                state.refreshing
            );

            setDisabled("cancelCreateAccountBtn", false);
            setDisabled("closeCreateDialogBtn", false);
            setDisabled("accountTerms", false);

            const availableTypes =
                getAvailableAccountTypes();

            accountTypeInputs.forEach(input => {

                input.disabled =
                    !availableTypes.includes(input.value);
            });

            updateCreateButtons();
        }
    }

    /* ==========================================
       19. CLEAR ACCOUNT DETAILS
       ========================================== */

    function clearAccountDetails() {

        state.selectedAccount = null;

        [

            "detailHolderName",

            "detailAccountNumber",

            "detailAccountType",

            "detailIfscCode",

            "detailBalance",

            "detailStatus",

            "detailCreatedAt"

        ].forEach(id => setText(id, "--"));

        setDisabled("copyAccountNumberBtn", true);

        setDisabled("detailDepositBtn", true);

        setDisabled("detailWithdrawBtn", true);

        clearMessage("detailTransactionMessage");
    }

    /* ==========================================
       20. LOAD ACCOUNT DETAILS
       ========================================== */

    async function openAccountDetails(accountId) {

        if (

            !bankingReady() ||

            !state.accounts.some(
                account => account.id === accountId
            )

        ) return;

        const requestId = ++state.detailsRequest;

        clearAccountDetails();

        try {

            const data = await apiRequest(

                `${API.ACCOUNTS}/${encodeURIComponent(accountId)}`
            );

            if (

                state.sessionEnded ||

                requestId !== state.detailsRequest ||

                !bankingReady()

            ) return;

            const account = data.account;

            if (

                !isValidAccount(account) ||

                account.id !== accountId

            ) {

                throw new ApiError(
                    "Account details unavailable."
                );
            }

            state.selectedAccount = account;

            setText(

                "detailHolderName",

                account.accountHolderName
            );

            const validAccountNumber =

                typeof account.accountNumber === "string" &&

                /^\d{12}$/.test(account.accountNumber);

            setText(

                "detailAccountNumber",

                validAccountNumber

                    ? account.accountNumber

                    : account.maskedAccountNumber
            );

            setText(

                "detailAccountType",

                formatAccountType(account.accountType)
            );

            setText(

                "detailIfscCode",

                account.ifscCode
            );

            setText(

                "detailBalance",

                formatMoney(account.balance)
            );

            setText(

                "detailStatus",

                account.accountStatus
            );

            setText(

                "detailCreatedAt",

                formatDate(account.createdAt)
            );

            setDisabled(

                "copyAccountNumberBtn",

                !validAccountNumber
            );

            const restrictionMessage =
                getRestrictionMessage(account);

            if (restrictionMessage) {

                showMessage(

                    "detailTransactionMessage",

                    restrictionMessage,

                    "warning"
                );

            } else {

                showMessage(

                    "detailTransactionMessage",

                    "This account is eligible for deposit and withdrawal.",

                    "success"
                );
            }

            updateTransactionButtons();

            if (!detailsDialog.open) {

                detailsDialog.showModal();
            }

        } catch (error) {

            if (

                !state.sessionEnded &&

                requestId === state.detailsRequest

            ) {

                showToast(error.message, "error");
            }
        }
    }

    function closeAccountDetails() {

        state.detailsRequest++;

        if (detailsDialog.open) {

            detailsDialog.close();
        }

        clearAccountDetails();
    }

    /* ==========================================
       21. COPY ACCOUNT NUMBER
       ========================================== */

    async function copyAccountNumber() {

        const accountNumber =
            state.selectedAccount?.accountNumber;

        if (

            state.sessionEnded ||

            state.loggingOut ||

            !/^\d{12}$/.test(accountNumber || "")

        ) return;

        try {

            await navigator.clipboard.writeText(
                accountNumber
            );

            showToast("Account number copied.");

        } catch {

            showToast(

                "Unable to copy. Select the account number manually.",

                "warning"
            );
        }
    }

    /* ==========================================
       22. RESPONSIVE SIDEBAR
       ========================================== */

    function openSidebar() {

        $("sidebar").classList.add("open");

        setHidden("sidebarOverlay", false);

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            "true"
        );
    }

    function closeSidebar() {

        $("sidebar").classList.remove("open");

        setHidden("sidebarOverlay", true);

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            "false"
        );
    }

    function toggleSidebar() {

        if ($("sidebar").classList.contains("open")) {

            closeSidebar();

        } else {

            openSidebar();
        }
    }

    /* ==========================================
       23. SIDEBAR TRANSACTION LINKS
       ========================================== */

    function configureTransactionLinks() {

        const links = [

            [
                "depositNavLink",
                "/deposit.html",
                canDeposit
            ],

            [
                "withdrawNavLink",
                "/withdraw.html",
                canWithdraw
            ]
        ];

        links.forEach(([id, path, eligibility]) => {

            const link = $(id);

            if (!link) return;

            link.href = path;

            link.addEventListener("click", event => {

                if (

                    !bankingReady() ||

                    !state.accounts.some(eligibility)

                ) {

                    event.preventDefault();

                    showToast(

                        "No eligible account is available for this transaction.",

                        "warning"
                    );

                    return;
                }

                closeSidebar();
            });
        });
    }

    /* ==========================================
       24. SECURE LOGOUT
       ========================================== */

    async function logout() {

        if (

            state.loggingOut ||

            state.creating ||

            state.sessionEnded

        ) return;

        state.loggingOut = true;

        clearSensitiveData();

        setDisabled("confirmLogoutBtn", true);

        setDisabled("cancelLogoutBtn", true);

        setDisabled("refreshBtn", true);

        updateCreateButtons();

        showMessage(

            "logoutMessage",

            "Ending your secure session...",

            "info"
        );

        try {

            await securePost(API.LOGOUT);

            endSession();

        } catch (error) {

            if (!state.sessionEnded) {

                showMessage(

                    "logoutMessage",

                    "Logout could not be confirmed. Please try again.",

                    "error"
                );
            }

        } finally {

            state.loggingOut = false;

            setDisabled("confirmLogoutBtn", false);

            setDisabled("cancelLogoutBtn", false);

            setDisabled(

                "refreshBtn",

                state.sessionEnded ||
                state.loading ||
                state.refreshing
            );

            updateCreateButtons();
        }
    }

    /* ==========================================
       25. REFRESH ACCOUNT DATA
       ========================================== */

    async function refreshAccounts(manual = false) {

        if (

            state.refreshing ||

            state.loading ||

            state.creating ||

            state.loggingOut ||

            state.sessionEnded ||

            createDialog.open ||

            detailsDialog.open ||

            logoutDialog.open

        ) return;

        state.refreshing = true;

        setDisabled("refreshBtn", true);

        updateCreateButtons();

        try {

            const authenticated = await loadProfile();

            if (!authenticated || state.sessionEnded) {

                return;
            }

            const loaded = await loadAccounts();

            if (manual && loaded) {

                showToast("Accounts refreshed.");
            }

        } catch (error) {

            if (!state.sessionEnded) {

                clearSensitiveData();

                showMessage(

                    "pageMessage",

                    "Unable to verify your session. Refresh or login again.",

                    "error"
                );
            }

        } finally {

            state.refreshing = false;

            setDisabled(

                "refreshBtn",

                state.sessionEnded ||
                state.loading ||
                state.creating ||
                state.loggingOut
            );

            updateCreateButtons();
        }
    }

    /* ==========================================
       26. EVENT LISTENERS
       ========================================== */

    createButtons.forEach(button => {

        button.addEventListener(

            "click",

            openCreateAccountDialog
        );
    });

    createForm.addEventListener(

        "submit",

        createAccount
    );

    createForm.addEventListener(

        "change",

        updateCreateForm
    );

    $("closeCreateDialogBtn").addEventListener(

        "click",

        closeCreateAccountDialog
    );

    $("cancelCreateAccountBtn").addEventListener(

        "click",

        closeCreateAccountDialog
    );

    createDialog.addEventListener("cancel", event => {

        event.preventDefault();

        closeCreateAccountDialog();
    });

    $("closeDetailsBtn").addEventListener(

        "click",

        closeAccountDetails
    );

    $("doneDetailsBtn").addEventListener(

        "click",

        closeAccountDetails
    );

    detailsDialog.addEventListener("close", () => {

        state.detailsRequest++;

        clearAccountDetails();
    });

    $("copyAccountNumberBtn").addEventListener(

        "click",

        copyAccountNumber
    );

    $("detailDepositBtn")?.addEventListener(

        "click",

        () => {

            if (state.selectedAccount) {

                navigateToTransaction(

                    state.selectedAccount.id,

                    "deposit"
                );
            }
        }
    );

    $("detailWithdrawBtn")?.addEventListener(

        "click",

        () => {

            if (state.selectedAccount) {

                navigateToTransaction(

                    state.selectedAccount.id,

                    "withdraw"
                );
            }
        }
    );

    $("menuToggleBtn").addEventListener(

        "click",

        toggleSidebar
    );

    $("sidebarOverlay").addEventListener(

        "click",

        closeSidebar
    );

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

    $("refreshBtn").addEventListener("click", () => {

        refreshAccounts(true);
    });

    $("logoutBtn").addEventListener("click", () => {

        if (

            state.creating ||

            state.loggingOut ||

            state.sessionEnded

        ) return;

        clearMessage("logoutMessage");

        if (!logoutDialog.open) {

            logoutDialog.showModal();
        }
    });

    $("cancelLogoutBtn").addEventListener("click", () => {

        if (!state.loggingOut) {

            logoutDialog.close();
        }
    });

    $("confirmLogoutBtn").addEventListener(

        "click",

        logout
    );

    logoutDialog.addEventListener("cancel", event => {

        if (state.loggingOut) {

            event.preventDefault();
        }
    });

    logoutDialog.addEventListener("close", () => {

        if (!state.sessionEnded && !state.loggingOut) {

            refreshAccounts(false);
        }
    });

    /* ==========================================
       27. BROWSER SESSION PROTECTION
       ========================================== */

    window.addEventListener("pagehide", () => {

        state.sessionEnded = true;

        clearSensitiveData();

        for (const dialog of [

            createDialog,
            detailsDialog,
            logoutDialog

        ]) {

            if (dialog.open) {

                dialog.close();
            }
        }

        setHidden("accountsApp", true);
    });

    window.addEventListener("pageshow", event => {

        if (event.persisted) {

            window.location.reload();
        }
    });

    document.addEventListener(

        "visibilitychange",

        () => {

            if (

                document.visibilityState === "visible" &&

                !state.sessionEnded &&

                state.user

            ) {

                refreshAccounts(false);
            }
        }
    );

    window.addEventListener("online", () => {

        if (

            !state.sessionEnded &&

            state.user

        ) {

            refreshAccounts(false);
        }
    });

    window.addEventListener("offline", () => {

        showToast(

            "Network connection unavailable.",

            "warning"
        );
    });

    /* ==========================================
       28. APPLICATION INITIALIZATION
       ========================================== */

    async function initialize() {

        configureTransactionLinks();

        updateCreateButtons();

        try {

            const authenticated = await loadProfile();

            if (!authenticated || state.sessionEnded) {

                return;
            }

            setHidden("pageLoader", true);

            setHidden("accountsApp", false);

            await loadAccounts();

        } catch (error) {

            if (state.sessionEnded) return;

            clearSensitiveData();

            setHidden("accountsApp", true);

            const loader = $("pageLoader");

            loader.replaceChildren();

            const title = document.createElement("h2");

            title.textContent = "NEXA BANK";

            const message = document.createElement("p");

            message.textContent = error.message;

            const retry = document.createElement("button");

            retry.type = "button";

            retry.className = "primary-btn";

            retry.textContent = "Retry";

            retry.addEventListener("click", () => {

                window.location.reload();
            });

            const login = document.createElement("a");

            login.href = "/login.html";

            login.className = "secondary-btn";

            login.textContent = "Return to Login";

            loader.append(

                title,

                message,

                retry,

                login
            );

            setHidden("pageLoader", false);
        }
    }
    /* ==========================================
       29. TRANSACTION HISTORY & BANK STATEMENTS
       Phase 25.12.4
       ========================================== */

    function canViewTransactionHistory(account) {

        return Boolean(

            bankingReady() &&

            isValidAccount(account) &&

            state.accounts.some(
                item => item.id === account.id
            )
        );
    }

    function navigateToAccountHistory(accountId) {

        if (!bankingReady()) {

            showToast(
                "Please wait for account verification.",
                "warning"
            );

            return;
        }

        if (
            !Number.isSafeInteger(accountId) ||
            accountId <= 0
        ) {

            showToast(
                "Invalid account selection.",
                "error"
            );

            return;
        }

        const account = state.accounts.find(
            item => item.id === accountId
        );

        if (!canViewTransactionHistory(account)) {

            showToast(
                "Account history is unavailable.",
                "warning"
            );

            return;
        }

        const query = new URLSearchParams({

            accountId: String(accountId)

        });

        closeSidebar();

        window.location.assign(
            `/transactions.html?${query.toString()}`
        );
    }

    /* ==========================================
       30. HISTORY BUTTON AVAILABILITY
       ========================================== */

    function updateHistoryButtons() {

        const ready = bankingReady();

        const cards = $("accountsGrid")
            .querySelectorAll(".bank-account-card");

        cards.forEach(card => {

            const accountId = Number(
                card.dataset.accountId
            );

            const account = state.accounts.find(
                item => item.id === accountId
            );

            const available =
                canViewTransactionHistory(account);

            const buttons = card.querySelectorAll(
                '[data-action="transactions"], ' +
                '[data-action="statement"]'
            );

            buttons.forEach(button => {

                button.disabled = !available;

            });

        });

        const selected = state.selectedAccount;

        const detailsAvailable =

            ready &&

            canViewTransactionHistory(selected);

        setDisabled(
            "detailTransactionsBtn",
            !detailsAvailable
        );

        setDisabled(
            "detailStatementBtn",
            !detailsAvailable
        );

        const links = [

            "transactionsNavLink",

            "welcomeTransactionsLink",

            "bankStatementLink"

        ];

        links.forEach(id => {

            const link = $(id);

            if (!link) return;

            if (ready) {

                link.removeAttribute("aria-disabled");

                link.removeAttribute("tabindex");

            } else {

                link.setAttribute(
                    "aria-disabled",
                    "true"
                );

                link.setAttribute(
                    "tabindex",
                    "-1"
                );

            }

        });
    }

    /* ==========================================
       31. EXTEND EXISTING TRANSACTION CONTROLS
       ========================================== */

    const originalUpdateTransactionButtons =
        updateTransactionButtons;

    updateTransactionButtons = function () {

        originalUpdateTransactionButtons();

        updateHistoryButtons();

    };

    const originalClearAccountDetails =
        clearAccountDetails;

    clearAccountDetails = function () {

        originalClearAccountDetails();

        setDisabled(
            "detailTransactionsBtn",
            true
        );

        setDisabled(
            "detailStatementBtn",
            true
        );

    };

    /* ==========================================
       32. ACCOUNT CARD HISTORY EVENTS
       ========================================== */

    $("accountsGrid").addEventListener(
        "click",
        event => {

            if (!(event.target instanceof Element)) {
                return;
            }

            const button = event.target.closest(

                '[data-action="transactions"], ' +
                '[data-action="statement"]'

            );

            if (!button || button.disabled) {

                return;

            }

            const card = button.closest(
                ".bank-account-card"
            );

            if (!card) return;

            event.preventDefault();

            const accountId = Number(
                card.dataset.accountId
            );

            navigateToAccountHistory(accountId);

        }
    );

    /* ==========================================
       33. ACCOUNT DETAILS HISTORY EVENTS
       ========================================== */

    $("detailTransactionsBtn")?.addEventListener(

        "click",

        () => {

            if (!state.selectedAccount) return;

            navigateToAccountHistory(
                state.selectedAccount.id
            );

        }

    );

    $("detailStatementBtn")?.addEventListener(

        "click",

        () => {

            if (!state.selectedAccount) return;

            navigateToAccountHistory(
                state.selectedAccount.id
            );

        }

    );

    /* ==========================================
       34. SECURE HISTORY NAVIGATION LINKS
       ========================================== */

    function configureHistoryLinks() {

        const links = [

            "transactionsNavLink",

            "welcomeTransactionsLink",

            "bankStatementLink"

        ];

        links.forEach(id => {

            const link = $(id);

            if (!link) return;

            link.href = "/transactions.html";

            link.addEventListener("click", event => {

                if (

                    !bankingReady() ||

                    link.getAttribute(
                        "aria-disabled"
                    ) === "true"

                ) {

                    event.preventDefault();

                    showToast(

                        "Please wait for secure account verification.",

                        "warning"

                    );

                    return;

                }

                closeSidebar();

            });

        });
    }

    configureHistoryLinks();
    initialize();

});

/* ==========================================
   END OF NEXA BANK ACCOUNT MANAGEMENT SYSTEM
   ========================================== */
