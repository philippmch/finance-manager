package com.example.finance.service;

import com.example.finance.dto.TransferRequest;
import com.example.finance.exception.ApiException;
import com.example.finance.model.Account;
import com.example.finance.model.Transaction;
import com.example.finance.repository.AccountRepository;
import com.example.finance.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class TransferService {
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final CategoryService categoryService;
    private final TransactionService transactionService;

    public TransferService(AccountRepository accounts, TransactionRepository transactions, CategoryService categoryService,
                           TransactionService transactionService) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.categoryService = categoryService;
        this.transactionService = transactionService;
    }

    @Transactional
    public List<Transaction> create(TransferRequest request) {
        if (request == null || request.fromAccountId() == null || request.toAccountId() == null) {
            throw ApiException.badRequest("Transfer source and destination accounts are required");
        }
        ensureSingleLedgerCurrency();
        if (request.fromAccountId().equals(request.toAccountId())) throw ApiException.badRequest("Transfer accounts must be different");
        if (request.amount() == null || request.amount().signum() <= 0) throw ApiException.badRequest("Transfer amount must be greater than zero");
        Account from = accounts.findById(request.fromAccountId()).filter(a -> !a.isArchived()).orElseThrow(() -> ApiException.badRequest("Source account is missing or archived"));
        Account to = accounts.findById(request.toAccountId()).filter(a -> !a.isArchived()).orElseThrow(() -> ApiException.badRequest("Destination account is missing or archived"));
        if (!from.getCurrency().equalsIgnoreCase(to.getCurrency())) throw ApiException.badRequest("Transfer accounts must use the same currency");
        Transaction.TransactionStatus status;
        try { status = request.statusValue(); }
        catch (IllegalArgumentException ex) { throw ApiException.badRequest("Unsupported transaction status"); }
        String groupId = UUID.randomUUID().toString();
        Transaction outgoing = leg(request, from.getId(), Transaction.TransactionType.EXPENSE, groupId, status);
        Transaction incoming = leg(request, to.getId(), Transaction.TransactionType.INCOME, groupId, status);
        // Save both in one transaction. A failure at either insert rolls back both legs.
        return List.of(transactions.save(outgoing), transactions.save(incoming));
    }

    @Transactional
    public void delete(String groupId) {
        if (groupId == null || groupId.isBlank()) throw ApiException.badRequest("Transfer group id is required");
        groupId = groupId.trim();
        List<Transaction> legs = transactions.findByTransferGroupId(groupId);
        if (legs.isEmpty()) throw ApiException.notFound("Transfer group was not found");
        validateBalancedGroup(groupId, legs);
        LocalDateTime now = LocalDateTime.now();
        for (Transaction leg : legs) {
            leg.setDeleted(true);
            leg.setDeletedAt(now);
            transactions.save(leg);
        }
    }

    /** Restores both legs as one atomic operation; a single leg can never be
     * restored through the generic transaction endpoint. */
    @Transactional
    public List<Transaction> restore(String groupId) {
        if (groupId == null || groupId.isBlank()) throw ApiException.badRequest("Transfer group id is required");
        groupId = groupId.trim();
        List<Transaction> legs = transactions.findByTransferGroupId(groupId);
        if (legs.isEmpty()) throw ApiException.notFound("Transfer group was not found");
        validateBalancedGroup(groupId, legs);
        boolean anyDeleted = legs.stream().anyMatch(Transaction::isDeleted);
        boolean allDeleted = legs.stream().allMatch(Transaction::isDeleted);
        if (anyDeleted && !allDeleted) throw ApiException.conflict("Transfer group has only one deleted leg");
        if (allDeleted) {
            for (Transaction leg : legs) { leg.setDeleted(false); leg.setDeletedAt(null); }
            transactions.saveAll(legs);
        }
        return legs;
    }

    /**
     * Imports an already parsed CSV transfer group while retaining its group
     * identifier.  Validation runs before the first INSERT and both legs are
     * saved in the caller's transaction.
     */
    @Transactional
    public List<Transaction> importGroup(String groupId, List<Transaction> incoming) {
        if (groupId == null || groupId.isBlank() || incoming == null) throw ApiException.badRequest("Transfer group is invalid");
        ensureSingleLedgerCurrency();
        if (transactions.findByTransferGroupId(groupId).size() > 0) throw ApiException.conflict("A transfer group with that id already exists");
        if (incoming.size() != 2 || incoming.stream().anyMatch(leg -> leg.getTransferGroupId() == null || !groupId.equals(leg.getTransferGroupId()))) {
            throw ApiException.badRequest("Transfer group " + groupId + " must contain exactly two legs");
        }
        validateBalancedGroup(groupId, incoming);
        List<Transaction> saved = new java.util.ArrayList<>();
        for (Transaction leg : incoming) saved.add(transactionService.createImportedTransferLeg(leg));
        return saved;
    }

    private void validateBalancedGroup(String groupId, List<Transaction> legs) {
        if (legs.size() != 2) throw ApiException.conflict("Transfer group " + groupId + " is incomplete");
        Transaction first = legs.get(0), second = legs.get(1);
        if (first.getType() == null || second.getType() == null || first.getType() == second.getType()
                || first.getAmount() == null || second.getAmount() == null
                || first.getAmount().compareTo(second.getAmount()) != 0
                || first.getAccountId() == null || second.getAccountId() == null
                || first.getAccountId().equals(second.getAccountId())) {
            throw ApiException.conflict("Transfer group " + groupId + " is not balanced");
        }
        Account firstAccount = accounts.findById(first.getAccountId()).orElseThrow(() -> ApiException.conflict("Transfer source account is missing"));
        Account secondAccount = accounts.findById(second.getAccountId()).orElseThrow(() -> ApiException.conflict("Transfer destination account is missing"));
        if (firstAccount.isArchived() || secondAccount.isArchived()) {
            throw ApiException.conflict("Transfers belonging to an archived account cannot be changed; restore the account first");
        }
        if (!firstAccount.getCurrency().equalsIgnoreCase(secondAccount.getCurrency())) throw ApiException.conflict("Transfer accounts use different currencies");
    }

    private void ensureSingleLedgerCurrency() {
        Set<String> currencies = new LinkedHashSet<>();
        for (Account account : accounts.findAll()) {
            if (account.getCurrency() != null && !account.getCurrency().isBlank()) {
                currencies.add(account.getCurrency().trim().toUpperCase(Locale.ROOT));
            }
        }
        if (currencies.size() > 1) {
            throw ApiException.conflict(
                    "Transfers require one ledger currency; configure a single currency first");
        }
    }

    private Transaction leg(TransferRequest request, Long accountId, Transaction.TransactionType type,
                            String groupId, Transaction.TransactionStatus status) {
        Transaction transaction = new Transaction();
        transaction.setDescription(request.descriptionOrDefault());
        transaction.setAmount(request.amount().setScale(2, java.math.RoundingMode.UNNECESSARY));
        transaction.setDate(request.date());
        transaction.setCategory("Transfer");
        transaction.setCategoryId(categoryService.findOrCreate("Transfer", type).getId());
        transaction.setType(type);
        transaction.setAccountId(accountId);
        transaction.setNotes(request.notes() == null ? null : request.notes().trim());
        transaction.setStatus(status);
        transaction.setTransferGroupId(groupId);
        return transaction;
    }
}
