
// ======================================
// NEXA BANK - JAVASCRIPT
// ======================================

// HTML Elements

const backend = document.getElementById("backend");
const database = document.getElementById("database");
const message = document.getElementById("message");
const button = document.getElementById("checkButton");

// Check Backend and Database Connection

async function checkConnection() {

    button.disabled = true;
    button.textContent = "Connecting...";

    backend.textContent = "Checking...";
    database.textContent = "Checking...";

    backend.className = "";
    database.className = "";
    message.className = "";

    message.textContent =
        "Checking system connection...";

    try {

        // Send Request to Java Backend

        const response = await fetch("/api/status");

        if (!response.ok) {
            throw new Error("Connection failed");
        }

        // Convert Response to JSON

        const data = await response.json();

        // Update Website

        backend.textContent = data.backend;
        database.textContent = data.database;

        backend.className = "online";
        database.className = "online";

        message.textContent =
            "All systems connected successfully!";

        message.className = "online";

        console.log("NEXA BANK:", data);

    } catch (error) {

        backend.textContent = "Check failed";
        database.textContent = "Not verified";

        backend.className = "offline";
        database.className = "offline";

        message.textContent =
            "Please check Java server and MySQL connection.";

        message.className = "offline";

        console.error("Connection Error:", error);

    } finally {

        button.disabled = false;
        button.textContent = "Check Connection";

    }
}

// Button Click Event

button.addEventListener("click", checkConnection);

// Automatically Check When Website Opens

checkConnection();
