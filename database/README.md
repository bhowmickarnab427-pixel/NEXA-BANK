# NEXA BANK - Database Setup

## 1. Overview

NEXA BANK is an educational banking simulation
using Java, Spring Boot and MySQL.

All account balances and financial transactions
are simulated.

## 2. Requirements

- MySQL 8.0.29 or later compatible version
- Java 21
- Maven
- MySQL Command Line Client or MySQL Workbench
- Database administration privileges for setup

## 3. Database Configuration

Database Name: nexa_bank

Storage Engine: InnoDB

Character Set: utf8mb4

Database Time Zone: UTC

## 4. Fresh Database Installation

Stop the Spring Boot application before setup.

Execute the following SQL files in order.

| Order | SQL File |
|-------|----------|
| 1 | schema.sql |
| 2 | migrations/001_create_bank_accounts.sql |
| 3 | migrations/002_create_transactions.sql |
| 4 | transaction_type_upgrade.sql |
| 5 | money_transfer.sql |
| 6 | migrations/003_create_user_profiles.sql |
| 7 | migrations/004_add_session_version.sql |
| 8 | migrations/005_create_email_reservations.sql |
| 9 | migrations/006_add_profile_version.sql |

Review every SQL execution result before continuing.

Stop immediately if any migration fails.

This installation sequence requires fresh database
integration testing before it can be considered verified.

## 5. Database Tables

The database includes the following tables:

- users
- email_verification_tokens
- bank_accounts
- transactions
- money_transfers
- user_profiles
- email_reservations

## 6. Database Security Features

- Unique customer email addresses
- Unique mobile numbers
- Foreign key protection
- Transaction balance validation
- Transfer idempotency protection
- Session version tracking
- Profile optimistic locking
- Permanent email reservation
- Email reservation deletion protection
- Retired email modification protection

## 7. Permanent Email Reservation Policy

Each customer may have only one active reserved email.

Previously retired email addresses cannot be reused.

Email reservation records must not be deleted.

Email change operations must preserve the permanent
email reservation history.

Database administrators with unrestricted privileges
can bypass certain database protections.

## 8. Profile Version Security

The user_profiles table contains a profile_version
column for JPA optimistic locking.

Profile versions must be non-negative.

The application uses profile versions to detect
stale profile updates and outdated OTP requests.

## 9. Existing Database Upgrade

Before upgrading an existing database:

1. Stop the Spring Boot application.
2. Create a complete database backup.
3. Verify the backup.
4. Inspect existing tables and constraints.
5. Identify missing migrations.
6. Execute only the required migrations.
7. Verify the resulting database structure.
8. Restart the application after validation.

Do not blindly execute all migration files against
an existing database.

MySQL DDL statements can cause implicit commits.

Migration scripts do not automatically repair every
possible existing schema inconsistency.

## 10. Database Verification

Execute the following SQL commands:

```sql
USE nexa_bank;

SHOW TABLES;

SHOW CREATE TABLE users;

SHOW CREATE TABLE bank_accounts;

SHOW CREATE TABLE transactions;

SHOW CREATE TABLE money_transfers;

SHOW CREATE TABLE user_profiles;

SHOW CREATE TABLE email_reservations;

SHOW TRIGGERS;
```

## 11. Application Configuration

Configure database credentials through environment
variables.

Required database environment variables:

- DB_URL
- DB_USERNAME
- DB_PASSWORD

Example database URL:

jdbc:mysql://localhost:3306/nexa_bank

Never commit real passwords or Gmail App Passwords
to the GitHub repository.

Use a restricted database account for application
runtime instead of the MySQL root account.

## 12. Hibernate Configuration

The application uses:

spring.jpa.hibernate.ddl-auto=validate

Database migrations must be completed before
starting the Spring Boot application.

## 13. Migration Testing Status

- Migration files documented
- Local database structure inspected
- Fresh database installation testing pending
- Backup restoration testing pending
- Runtime security testing pending

## 14. Disclaimer

NEXA BANK is an educational banking simulation.

It is not a licensed banking platform and must not
be used to process real financial transactions.

---

NEXA BANK
Database Documentation
