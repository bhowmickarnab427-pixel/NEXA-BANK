package com.nexabank.event;

import com.nexabank.service.TransactionEmailService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;


/* ==========================================
   NEXA BANK - TRANSACTION EMAIL LISTENER
========================================== */

@Component
public class TransactionEmailListener {

    private static final Logger logger =
            LoggerFactory.getLogger(
                    TransactionEmailListener.class
            );

    private final TransactionEmailService
            transactionEmailService;


    /* ==========================================
       CONSTRUCTOR
    ========================================== */

    public TransactionEmailListener(

            TransactionEmailService transactionEmailService

    ) {

        this.transactionEmailService =
                transactionEmailService;

    }


    /* ==========================================
       AFTER COMMIT TRANSACTION EVENT
    ========================================== */

    @TransactionalEventListener(

            phase = TransactionPhase.AFTER_COMMIT,

            fallbackExecution = false

    )
    public void handleTransactionCompleted(

            TransactionCompletedEvent event

    ) {

        if (event == null) {

            logger.warn(
                    "Transaction email event was missing."
            );

            return;

        }

        if (!event.isCompleted()) {

            logger.warn(
                    "Email skipped for incomplete transaction."
            );

            return;

        }

        try {

            boolean emailSent;

            if (event.isDeposit()) {

                emailSent = sendDepositNotification(
                        event
                );

            } else if (event.isWithdrawal()) {

                emailSent = sendWithdrawalNotification(
                        event
                );

            } else {

                logger.warn(
                        "Unsupported transaction notification type."
                );

                return;

            }


            if (emailSent) {

                logger.info(

                        "Transaction notification accepted by mail server. Type: {}",

                        event.getTransactionType()

                );

            } else {

                logger.warn(

                        "Transaction completed but email notification failed. Type: {}",

                        event.getTransactionType()

                );

            }

        } catch (RuntimeException exception) {

            /*
             * The database transaction has already
             * been committed successfully.
             *
             * Notification failure must not change
             * the completed transaction.
             *
             * Never log customer credentials,
             * email addresses or account numbers.
             */

            logger.error(

                    "Transaction notification processing failed. Type: {}, Error: {}",

                    event.getTransactionType(),

                    exception.getClass().getSimpleName()

            );

        }

    }


    /* ==========================================
       DEPOSIT NOTIFICATION
    ========================================== */

    private boolean sendDepositNotification(

            TransactionCompletedEvent event

    ) {

        return transactionEmailService.sendDepositEmail(

                event.getCustomerEmail(),

                event.getCustomerName(),

                event.getMaskedAccountNumber(),

                event.getAccountType(),

                event.getAmount(),

                event.getUpdatedBalance(),

                event.getTransactionReference(),

                event.getTransactionDate()

        );

    }


    /* ==========================================
       WITHDRAWAL NOTIFICATION
    ========================================== */

    private boolean sendWithdrawalNotification(

            TransactionCompletedEvent event

    ) {

        return transactionEmailService.sendWithdrawalEmail(

                event.getCustomerEmail(),

                event.getCustomerName(),

                event.getMaskedAccountNumber(),

                event.getAccountType(),

                event.getAmount(),

                event.getUpdatedBalance(),

                event.getTransactionReference(),

                event.getTransactionDate()

        );

    }

}

/* ==========================================
   END OF TRANSACTION EMAIL LISTENER
========================================== */
