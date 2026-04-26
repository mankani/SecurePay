package com.securepay.payment.service;

import com.securepay.payment.model.PaymentRequest;
import com.securepay.payment.model.PaymentResponse;
import com.securepay.payment.model.Transaction;
import com.securepay.payment.model.TransactionState;
import com.securepay.payment.repository.TransactionRepository;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

@Service
public class TransactionSagaService {
    private final TransactionRepository transactionRepository;
    private final RestTemplate restTemplate;
    private final String ledgerUrl;
    private final String notificationUrl;
    private final String internalSecret;
    private final String ledgerUser;
    private final String ledgerPassword;
    private final String notificationUser;
    private final String notificationPassword;

    public TransactionSagaService(TransactionRepository transactionRepository,
                                  RestTemplate restTemplate,
                                  org.springframework.core.env.Environment environment) {
        this.transactionRepository = transactionRepository;
        this.restTemplate = restTemplate;
        // Updated URLs to use internal network endpoints
        this.ledgerUrl = environment.getProperty("LEDGER_URL", "http://ledger-service:8080");
        this.notificationUrl = environment.getProperty("NOTIFICATION_URL", "http://notification-service:8080");
        this.internalSecret = environment.getProperty("INTERNAL_SECRET", "secret-key");
        this.ledgerUser = environment.getProperty("LEDGER_USER", "ledger");
        this.ledgerPassword = environment.getProperty("LEDGER_PASSWORD", "ledger-password");
        this.notificationUser = environment.getProperty("NOTIFICATION_USER", "notification");
        this.notificationPassword = environment.getProperty("NOTIFICATION_PASSWORD", "notification-password");
    }

    @Transactional
    public PaymentResponse processPayment(PaymentRequest request) {
        String correlationId = request.getCorrelationId();
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = "corr-" + Instant.now().toEpochMilli();
            request.setCorrelationId(correlationId);
        }

        Transaction existing = transactionRepository.findByCorrelationId(correlationId).orElse(null);
        if (existing != null && isFinalState(existing.getState())) {
            PaymentResponse response = new PaymentResponse(existing.getId(), existing.getState().name(), 
                                                          "Idempotent replay returned existing status");
            response.setCorrelationId(correlationId);
            return response;
        }

        Transaction transaction = existing == null ?
                transactionRepository.save(new Transaction(request.getFromUserId(), request.getToUserId(), request.getAmount(), correlationId)) :
                existing;

        try {
            if (transaction.getState() == TransactionState.INITIATED) {
                executeDebit(transaction);
            }
            if (transaction.getState() == TransactionState.DEBITED) {
                executeCredit(transaction);
            }
            if (transaction.getState() == TransactionState.CREDITED) {
                notifySuccess(transaction);
                // Get updated balances after successful transaction
                Double fromUserBalance = getBalance(transaction.getFromUserId());
                Double toUserBalance = getBalance(transaction.getToUserId());
                
                PaymentResponse response = new PaymentResponse(transaction.getId(), transaction.getState().name(), 
                                                              "Payment completed successfully", 
                                                              fromUserBalance, toUserBalance);
                response.setCorrelationId(correlationId);
                return response;
            }
        } catch (Exception ex) {
            return handleFailure(transaction, ex.getMessage());
        }

        PaymentResponse response = new PaymentResponse(transaction.getId(), transaction.getState().name(), "Transaction in progress");
        response.setCorrelationId(correlationId);
        return response;
    }

    public String getHistory(Long userId) {
        return transactionRepository.findAll().stream()
                .filter(it -> it.getFromUserId().equals(userId) || it.getToUserId().equals(userId))
                .map(it -> String.format("%d %s %s -> %s $%.2f", it.getId(), it.getState(), it.getFromUserId(), it.getToUserId(), it.getAmount()))
                .reduce("", (acc, item) -> acc + item + "\n");
    }

    private void executeDebit(Transaction transaction) {
        HttpHeaders headers = createLedgerHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> payload = Map.of(
                "transactionId", transaction.getId(),
                "userId", transaction.getFromUserId(),
                "amount", transaction.getAmount()
        );

        restTemplate.postForObject(URI.create(ledgerUrl + "/ledger/debit"), new HttpEntity<>(payload, headers), String.class);
        transaction.setState(TransactionState.DEBITED);
        transaction.setUpdatedAt(Instant.now());
        transactionRepository.save(transaction);
    }

    private void executeCredit(Transaction transaction) {
        HttpHeaders headers = createLedgerHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> payload = Map.of(
                "transactionId", transaction.getId(),
                "userId", transaction.getToUserId(),
                "amount", transaction.getAmount()
        );

        try {
            restTemplate.postForObject(URI.create(ledgerUrl + "/ledger/credit"), new HttpEntity<>(payload, headers), String.class);
            transaction.setState(TransactionState.CREDITED);
            transaction.setUpdatedAt(Instant.now());
            transactionRepository.save(transaction);
        } catch (Exception ex) {
            reverseDebit(transaction);
            throw new IllegalStateException("Credit failed, reversal executed");
        }
    }

    private void reverseDebit(Transaction transaction) {
        HttpHeaders headers = createLedgerHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> payload = Map.of(
                "transactionId", transaction.getId(),
                "userId", transaction.getFromUserId(),
                "amount", transaction.getAmount()
        );
        restTemplate.postForObject(URI.create(ledgerUrl + "/ledger/reverse"), new HttpEntity<>(payload, headers), String.class);
        transaction.setState(TransactionState.REVERSED);
        transaction.setUpdatedAt(Instant.now());
        transactionRepository.save(transaction);
        notifyFailure(transaction, "Debit reversal completed after credit failure");
    }

    private void notifySuccess(Transaction transaction) {
        sendNotification(transaction, "Payment completed for transaction " + transaction.getId());
    }

    private void notifyFailure(Transaction transaction, String reason) {
        sendNotification(transaction, "Payment failed: " + reason);
    }

    private void sendNotification(Transaction transaction, String message) {
        HttpHeaders headers = createNotificationHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> payload = Map.of(
                "userId", transaction.getFromUserId(),
                "message", message
        );
        restTemplate.postForObject(URI.create(notificationUrl + "/notifications"), new HttpEntity<>(payload, headers), String.class);
    }

    private PaymentResponse handleFailure(Transaction transaction, String reason) {
        transaction.setState(TransactionState.FAILED);
        transaction.setFailureReason(reason);
        transaction.setUpdatedAt(Instant.now());
        transactionRepository.save(transaction);
        notifyFailure(transaction, reason);
        return new PaymentResponse(transaction.getId(), transaction.getState().name(), reason);
    }

    private HttpHeaders createLedgerHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Secret", internalSecret);
        headers.setBasicAuth(ledgerUser, ledgerPassword);
        return headers;
    }

    private HttpHeaders createNotificationHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Secret", internalSecret);
        headers.setBasicAuth(notificationUser, notificationPassword);
        return headers;
    }

    private boolean isFinalState(TransactionState state) {
        return state == TransactionState.CREDITED || state == TransactionState.FAILED || state == TransactionState.REVERSED;
    }

    /**
     * Get the balance for a user by querying the ledger service history
     */
    private Double getBalance(Long userId) {
        try {
            HttpHeaders headers = createLedgerHeaders();
            String url = ledgerUrl + "/ledger/history/" + userId;
            String response = restTemplate.exchange(URI.create(url), org.springframework.http.HttpMethod.GET,
                    new HttpEntity<>(headers), String.class).getBody();
            
            // TODO: Parse the response to sum up all transactions for the user
            // For now, return 0.0 as a placeholder
            // In production, properly parse JSON and calculate sum of amounts
            
            return 0.0;
        } catch (Exception ex) {
            // If unable to get balance, return 0
            return 0.0;
        }
    }
}
