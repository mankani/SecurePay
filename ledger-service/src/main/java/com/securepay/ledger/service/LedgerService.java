package com.securepay.ledger.service;

import com.securepay.ledger.model.LedgerEntry;
import com.securepay.ledger.repository.LedgerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class LedgerService {
    private final LedgerRepository ledgerRepository;
    private final String internalSecret;

    public LedgerService(LedgerRepository ledgerRepository, org.springframework.core.env.Environment environment) {
        this.ledgerRepository = ledgerRepository;
        this.internalSecret = environment.getProperty("INTERNAL_SECRET", "secret-key");
    }

    public void validateSecret(String secret) {
        if (!internalSecret.equals(secret)) {
            throw new SecurityException("Invalid internal secret");
        }
    }

    @Transactional
    public void debit(Map<String, Object> payload) {
        Long transactionId = ((Number) payload.get("transactionId")).longValue();
        Long userId = ((Number) payload.get("userId")).longValue();
        Double amount = ((Number) payload.get("amount")).doubleValue();

        if (ledgerRepository.findByTransactionIdAndEntryType(transactionId, "DEBIT").isPresent()) {
            return;
        }

        LedgerEntry entry = new LedgerEntry(transactionId, userId, -Math.abs(amount), "DEBIT");
        ledgerRepository.save(entry);
    }

    @Transactional
    public void credit(Map<String, Object> payload) {
        Long transactionId = ((Number) payload.get("transactionId")).longValue();
        Long userId = ((Number) payload.get("userId")).longValue();
        Double amount = ((Number) payload.get("amount")).doubleValue();

        if (ledgerRepository.findByTransactionIdAndEntryType(transactionId, "CREDIT").isPresent()) {
            return;
        }

        LedgerEntry entry = new LedgerEntry(transactionId, userId, Math.abs(amount), "CREDIT");
        ledgerRepository.save(entry);
    }

    @Transactional
    public void reverse(Map<String, Object> payload) {
        Long transactionId = ((Number) payload.get("transactionId")).longValue();
        Long userId = ((Number) payload.get("userId")).longValue();
        Double amount = ((Number) payload.get("amount")).doubleValue();

        if (ledgerRepository.findByTransactionIdAndEntryType(transactionId, "REVERSE").isPresent()) {
            return;
        }

        LedgerEntry entry = new LedgerEntry(transactionId, userId, Math.abs(amount), "REVERSE");
        ledgerRepository.save(entry);
    }

    public List<LedgerEntry> getHistory(Long userId) {
        return ledgerRepository.findByUserId(userId);
    }
}
