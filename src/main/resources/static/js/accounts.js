
"use strict";

/* =========================================
   NEXA BANK - ACCOUNT MANAGEMENT SYSTEM
   ========================================= */

document.addEventListener("DOMContentLoaded", () => {

    const API = Object.freeze({

        PROFILE: "/api/user/me",

        ACCOUNTS: "/api/accounts",

        CREATE_ACCOUNT: "/api/accounts/create",

        SUMMARY: "/api/accounts/summary",

        CSRF: "/api/auth/csrf",

        LOGOUT: "/api/auth/logout"

    });

    const state = {

        user: null,

        accounts: [],

        accountsLoaded: false,

        loading: false,

        creating: false,

        loggingOut: false,

        sessionEnded: false,

        selectedAccount: null,

        detailsRequest: 0

    };


    // DOM ELEMENTS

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


    // COMMON HELPERS

    function setText(id, value) {

        const element = $(id);

        if (element) {

            element.textContent = value ?? "--";

        }

    }

    function setHidden(id, hidden) {

        const element = $(id);

        if (element) {

            element.hidden = hidden;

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

    function formatMoney(amount) {

        if (
            amount === null ||
            amount === undefined ||
            amount === ""
        ) {

            return "--";

        }

        const value = Number(amount);

        if (!Number.isFinite(value)) {

            return "--";

        }

        return new Intl.NumberFormat("en-IN", {

            style: "currency",

            currency: "INR",

            minimumFractionDigits: 2,

            maximumFractionDigits: 2

        }).format(value);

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


    // TOAST NOTIFICATIONS

    function showToast(message, type = "success") {

        const toast = document.createElement("div");

        toast.className = `toast ${type}`;

        toast.textContent = message;

        $("toastContainer").appendChild(toast);

        window.setTimeout(() => {

            toast.remove();

        }, 5000);

    }


    // API ERROR CLASS

    class ApiError extends Error {

        constructor(message, status = 0, code = "") {

            super(message);

            this.name = "ApiError";

            this.status = status;

            this.code = code;

        }

    }


    // SECURE API REQUEST

    async function apiRequest(url, options = {}) {

        if (state.sessionEnded) {

            throw new ApiError("Session ended.", 401);

        }

        const controller = new AbortController();

        const timeout = window.setTimeout(() => {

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

            if (!response.ok) {

                const fallbackMessages = {

                    400: "Invalid request.",

                    403: "Access denied. Please refresh or login again.",

                    404: "Account not found.",

                    409: "Account creation conflict.",

                    429: "Too many requests. Please wait.",

                    500: "An internal server error occurred.",

                    503: "Banking service is temporarily unavailable."

                };

                throw new ApiError(

                    data?.message ||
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
                    "Request timed out. Please refresh and check the result."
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

        }

    }


    // CSRF TOKEN

    async function getCsrfToken() {

        const data = await apiRequest(API.CSRF);

        if (
            typeof data.token !== "string" ||
            !data.token ||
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


    // SECURE POST REQUEST

    async function securePost(url, body) {

        const csrf = await getCsrfToken();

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


    // SESSION MANAGEMENT

    function clearSensitiveData() {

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

        clearAccountDetails();

        updateCreateButtons();

    }

    function endSession() {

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


    // LOAD USER PROFILE

    async function loadProfile() {

        const data = await apiRequest(API.PROFILE);

        const user = data.user;

        if (

            data.authenticated !== true ||

            !user ||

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


    // ACCOUNT TYPE AVAILABILITY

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

            state.sessionEnded ||

            !state.user ||

            !state.accountsLoaded ||

            state.loading ||

            state.creating ||

            state.loggingOut ||

            getAvailableAccountTypes().length === 0;

        for (const button of createButtons) {

            button.disabled = disabled;

        }

        updateCreateForm();

    }


    // LOAD ACCOUNT DATA

    async function loadAccounts() {

        if (
            state.loading ||
            state.sessionEnded ||
            state.loggingOut
        ) return false;

        state.loading = true;

        state.accountsLoaded = false;

        state.accounts = [];

        updateCreateButtons();

        clearMessage("pageMessage");

        setHidden("accountsLoading", false);

        setHidden("emptyState", true);

        $("accountsGrid").replaceChildren();

        $("refreshBtn").disabled = true;

        setText("totalBalance", "--");

        setText("totalAccounts", "--");

        setText("activeAccounts", "--");

        setText("frozenAccounts", "--");

        try {

            const data = await apiRequest(API.ACCOUNTS);

            if (state.sessionEnded) return false;

            if (!Array.isArray(data.accounts)) {

                throw new ApiError(
                    "Invalid account data."
                );

            }

            const validAccounts = data.accounts.every(
                account =>

                    account &&

                    Number.isSafeInteger(account.id) &&

                    account.id > 0 &&

                    ["SAVINGS", "CURRENT"].includes(
                        account.accountType
                    ) &&

                    ["ACTIVE", "FROZEN", "CLOSED"].includes(
                        account.accountStatus
                    )

            );

            if (!validAccounts) {

                throw new ApiError(
                    "Invalid account data."
                );

            }

            state.accounts = data.accounts;

            state.accountsLoaded = true;

            renderAccounts();

            setText(
                "totalAccounts",
                state.accounts.length
            );

            setText(

                "activeAccounts",

                state.accounts.filter(
                    account =>
                        account.accountStatus === "ACTIVE"
                ).length

            );

            setText(

                "frozenAccounts",

                state.accounts.filter(
                    account =>
                        account.accountStatus === "FROZEN"
                ).length

            );

            try {

                const summary =
                    await apiRequest(API.SUMMARY);

                if (!state.sessionEnded) {

                    setText(

                        "totalBalance",

                        formatMoney(summary.totalBalance)

                    );

                }

            } catch (error) {

                if (!state.sessionEnded) {

                    showMessage(

                        "pageMessage",

                        "Accounts loaded, but balance summary is unavailable.",

                        "warning"

                    );

                }

            }

            return !state.sessionEnded;

        } catch (error) {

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

            $("refreshBtn").disabled =
                state.sessionEnded ||
                state.loggingOut ||
                state.creating;

            updateCreateButtons();

        }

    }


    // RENDER ACCOUNT CARDS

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

            function field(name, value) {

                const element = fragment.querySelector(
                    `[data-field="${name}"]`
                );

                if (element) {

                    element.textContent = value ?? "--";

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

            detailsButton.addEventListener("click", () => {

                openAccountDetails(account.id);

            });

            grid.appendChild(fragment);

        }

    }


    // CREATE ACCOUNT DIALOG

    function openCreateAccountDialog() {

        if (

            state.sessionEnded ||

            state.loading ||

            state.creating ||

            state.loggingOut ||

            !state.accountsLoaded

        ) return;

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

            if (input) input.checked = true;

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

        $("submitCreateAccountBtn").disabled =

            state.sessionEnded ||

            state.creating ||

            state.loading ||

            state.loggingOut ||

            !state.accountsLoaded ||

            !selected ||

            !getAvailableAccountTypes().includes(
                selected?.value
            ) ||

            !$("accountTerms").checked;

    }

    function closeCreateAccountDialog() {

        if (state.creating) return;

        createDialog.close();

        createForm.reset();

        clearMessage("createAccountMessage");

        updateCreateForm();

    }


    // CREATE NEW ACCOUNT

    async function createAccount(event) {

        event.preventDefault();

        if (

            state.creating ||

            state.loading ||

            state.loggingOut ||

            state.sessionEnded ||

            !state.accountsLoaded

        ) return;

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

        $("refreshBtn").disabled = true;

        $("logoutBtn").disabled = true;

        $("cancelCreateAccountBtn").disabled = true;

        $("closeCreateDialogBtn").disabled = true;

        $("accountTerms").disabled = true;

        accountTypeInputs.forEach(input => {

            input.disabled = true;

        });

        showMessage(

            "createAccountMessage",

            "Creating your bank account securely...",

            "info"

        );

        try {

            await securePost(API.CREATE_ACCOUNT, {

                accountType: accountType

            });

            if (state.sessionEnded) return;

            createDialog.close();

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

            // Refresh after a failed request because
            // the server may already have committed it.

            await loadAccounts();

            if (state.sessionEnded) return;

            showMessage(

                "createAccountMessage",

                error.message +
                    " Check your account list before retrying.",

                "error"

            );

        } finally {

            state.creating = false;

            $("logoutBtn").disabled =
                state.sessionEnded;

            $("refreshBtn").disabled =
                state.sessionEnded || state.loading;

            $("cancelCreateAccountBtn").disabled = false;

            $("closeCreateDialogBtn").disabled = false;

            $("accountTerms").disabled = false;

            const availableTypes =
                getAvailableAccountTypes();

            accountTypeInputs.forEach(input => {

                input.disabled =
                    !availableTypes.includes(input.value);

            });

            updateCreateButtons();

        }

    }


    // ACCOUNT DETAILS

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

        $("copyAccountNumberBtn").disabled = true;

    }

    async function openAccountDetails(accountId) {

        if (

            state.sessionEnded ||

            state.loggingOut ||

            state.creating ||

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

                requestId !== state.detailsRequest

            ) return;

            const account = data.account;

            if (!account || account.id !== accountId) {

                throw new ApiError(
                    "Account details unavailable."
                );

            }

            state.selectedAccount = account;

            setText(
                "detailHolderName",
                account.accountHolderName
            );

            setText(
                "detailAccountNumber",
                account.accountNumber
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

            $("copyAccountNumberBtn").disabled =

                !/^\d{12}$/.test(
                    account.accountNumber || ""
                );

            if (!detailsDialog.open) {

                detailsDialog.showModal();

            }

        } catch (error) {

            if (!state.sessionEnded) {

                showToast(error.message, "error");

            }

        }

    }

    function closeAccountDetails() {

        state.detailsRequest++;

        detailsDialog.close();

        clearAccountDetails();

    }

    async function copyAccountNumber() {

        const accountNumber =
            state.selectedAccount?.accountNumber;

        if (

            state.sessionEnded ||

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


    // RESPONSIVE SIDEBAR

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


    // SECURE LOGOUT

    async function logout() {

        if (

            state.loggingOut ||

            state.creating ||

            state.sessionEnded

        ) return;

        state.loggingOut = true;

        $("confirmLogoutBtn").disabled = true;

        $("cancelLogoutBtn").disabled = true;

        $("refreshBtn").disabled = true;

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

                    error.message,

                    "error"

                );

            }

        } finally {

            state.loggingOut = false;

            $("confirmLogoutBtn").disabled = false;

            $("cancelLogoutBtn").disabled = false;

            $("refreshBtn").disabled =
                state.sessionEnded || state.loading;

            updateCreateButtons();

        }

    }


    // EVENT LISTENERS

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

    detailsDialog.addEventListener(
        "close",
        clearAccountDetails
    );

    $("copyAccountNumberBtn").addEventListener(
        "click",
        copyAccountNumber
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

    $("refreshBtn").addEventListener("click", async () => {

        if (

            state.loading ||

            state.creating ||

            state.loggingOut ||

            state.sessionEnded

        ) return;

        if (await loadAccounts()) {

            showToast("Accounts refreshed.");

        }

    });

    $("logoutBtn").addEventListener("click", () => {

        if (state.creating || state.loggingOut) return;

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


    // BROWSER SESSION PROTECTION

    window.addEventListener("pagehide", () => {

        state.sessionEnded = true;

        clearSensitiveData();

        setHidden("accountsApp", true);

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

                state.sessionEnded ||

                state.loading ||

                state.creating ||

                state.loggingOut ||

                !state.user ||

                createDialog.open ||

                detailsDialog.open ||

                logoutDialog.open

            ) return;

            try {

                if (await loadProfile()) {

                    await loadAccounts();

                }

            } catch (error) {

                if (!state.sessionEnded) {

                    clearSensitiveData();

                    showMessage(

                        "pageMessage",

                        "Unable to verify your session. Please reload this page.",

                        "error"

                    );

                }

            }

        }

    );


    // INITIALIZE APPLICATION

    async function initialize() {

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

            loader.append(title, message, retry, login);

        }

    }

    initialize();

});
