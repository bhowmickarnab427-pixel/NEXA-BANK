package com.nexabank.service;

import com.nexabank.event.TransactionCompletedEvent;
import com.nexabank.model.BankAccount;
import com.nexabank.model.Transaction;
import com.nexabank.model.Transaction.TransactionType;
import com.nexabank.model.User;

import com.nexabank.repository.BankAccountRepository;
import com.nexabank.repository.TransactionRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;


import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.ArrayList;

/* ==========================================
   NEXA BANK - TRANSACTION SERVICE
   PHASE 26 - MONEY TRANSFER INTEGRATION
========================================== */

@Service
public class TransactionService {
