package com.nexabank.event;

import com.nexabank.service.TransferNotificationEmailService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class TransferEmailListener {

    // ==========================================
    // 1. LOGGER
    // ==========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransferEmailListener.class
            );

    // ==========================================
    // 2. DEPENDENCIES
    // ==========================================

    private final TransferNotificationEmailService
            transferNotificationEmailService;

    // ==========================================
    // 3. CONSTRUCTOR
    // ==========================================

    public TransferEmailListener(
            TransferNotificationEmailService
                    transferNotificationEmailService
    ) {

        this.transferNotificationEmailService =
                transferNotificationEmailService;
    }

    // ==========================================
    // 4. LISTEN AFTER SUCCESSFUL DATABASE COMMIT
    // ==========================================

    @TransactionalEventListener(
            phase = TransactionPhase.AFTER_COMMIT,
            fallbackExecution = false
    )
    public void handleTransferCompleted(
            TransferCompletedEvent event
    ) {

        if (event == null) {
            return;
        }

        // Send sender debit notification.

        sendSenderNotification(event);

        // Send receiver credit notification.

        sendReceiverNotification(event);
    }

    // ==========================================
    // 5. SENDER DEBIT NOTIFICATION
    // ==========================================

    private void sendSenderNotification(
            TransferCompletedEvent event
    ) {

        try {

            transferNotificationEmailService
                    .sendDebitEmail(event);

            logger.info(
                    "Transfer debit notification submitted successfully."
            );

        } catch (Exception exception) {

            logger.warn(
                    "Transfer debit notification failed. Error type: {}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    // ==========================================
    // 6. RECEIVER CREDIT NOTIFICATION
    // ==========================================

    private void sendReceiverNotification(
            TransferCompletedEvent event
    ) {

        try {

            transferNotificationEmailService
                    .sendCreditEmail(event);

            logger.info(
                    "Transfer credit notification submitted successfully."
            );

        } catch (Exception exception) {

            logger.warn(
                    "Transfer credit notification failed. Error type: {}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    // ==========================================
    // END OF NEXA BANK TRANSFER EMAIL LISTENER
    // ==========================================
}
