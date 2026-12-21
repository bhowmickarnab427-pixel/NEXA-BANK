package com.nexabank.event;

import com.nexabank.service.EmailChangeNotificationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// ============================================
// NEXA BANK - EMAIL CHANGE EVENT LISTENER
// EDUCATIONAL BANKING SIMULATION
// ============================================

@Component
public class EmailChangeEventListener {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                EmailChangeEventListener.class
            );

    // ========================================
    // 2. DEPENDENCIES
    // ========================================

    private final EmailChangeNotificationService
            emailChangeNotificationService;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public EmailChangeEventListener(

            EmailChangeNotificationService
                    emailChangeNotificationService

    ) {

        this.emailChangeNotificationService =
                emailChangeNotificationService;
    }

    // ========================================
    // 4. LISTEN AFTER SUCCESSFUL DATABASE COMMIT
    // ========================================

    @TransactionalEventListener(

            phase = TransactionPhase.AFTER_COMMIT,

            fallbackExecution = false

    )
    public void handleEmailChanged(
            EmailChangedEvent event
    ) {

        if (event == null) {

            return;
        }

        // Notify previous email address.

        sendOldEmailNotification(event);

        // Notify newly registered email address.

        sendNewEmailNotification(event);
    }

    // ========================================
    // 5. OLD EMAIL SECURITY ALERT
    // ========================================

    private void sendOldEmailNotification(
            EmailChangedEvent event
    ) {

        try {

            emailChangeNotificationService
                    .sendOldEmailAlert(event);

            logger.info(

                "Email change security alert submitted successfully."
            );

        } catch (Exception exception) {

            logger.warn(

                "Old email security notification failed. Error type: {}",

                exception.getClass().getSimpleName()
            );
        }
    }

    // ========================================
    // 6. NEW EMAIL CONFIRMATION
    // ========================================

    private void sendNewEmailNotification(
            EmailChangedEvent event
    ) {

        try {

            emailChangeNotificationService
                    .sendNewEmailConfirmation(event);

            logger.info(

                "New email confirmation submitted successfully."
            );

        } catch (Exception exception) {

            logger.warn(

                "New email confirmation failed. Error type: {}",

                exception.getClass().getSimpleName()
            );
        }
    }
}

// ============================================
// END OF NEXA BANK EMAIL CHANGE EVENT LISTENER
// ============================================
