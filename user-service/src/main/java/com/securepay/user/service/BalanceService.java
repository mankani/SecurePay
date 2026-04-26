package com.securepay.user.service;

import com.securepay.user.exception.ValidationException;
import com.securepay.user.model.User;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;

import com.securepay.user.repository.UserRepository;

import java.net.URI;
import java.util.List;
import java.util.Map;

@Service
public class BalanceService {
    private static final Logger logger = LoggerFactory.getLogger(BalanceService.class);
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final UserRepository userRepository;


    // Ledger service internal URL
    private static final String LEDGER_SERVICE_URL = "http://localhost:8082";

    public BalanceService(RestTemplate restTemplate, ObjectMapper objectMapper, UserRepository userRepository) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.userRepository = userRepository;
    }

    /**
     * Calculate the actual balance for a user by querying the ledger service
     * Balance = SUM of all debit/credit entries for the user
     * Debit = negative, Credit = positive
     */
    public ResponseEntity<User> saveUser(User user) {
        // This method can be used to trigger balance calculation and save it to the user record if needed
        // For now, we will calculate balance on the fly when requested

        if (user.getBalance() == null) {
            user.setBalance(0.0);
        }        
        user.setCreatedAt(System.currentTimeMillis());
        user.setUpdatedAt(System.currentTimeMillis());
        User savedUser = userRepository.save(user);
        

        if (savedUser.getBalance() != null && savedUser.getBalance() > 0) {
    Map<String, Object> request = Map.of(
        "userId", savedUser.getId(),
        "amount", savedUser.getBalance(),
        "type", "CREDIT",
        "description", "Initial balance"
    );

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setBasicAuth("ledger", "ledger-password");

    // Long userId = user.getId() != null ? user.getId() : 1L;

    HttpEntity<Map<String, Object>> entity = new HttpEntity<>(request, headers);

    String url = String.format("%s/ledger/debit", LEDGER_SERVICE_URL);

restTemplate.postForObject(
    url,
    entity,
    Void.class
);
    
}
        return new ResponseEntity<>(savedUser, HttpStatus.CREATED);
    }
    public Double calculateBalance(Long userId) {
        if (userId == null || userId <= 0) {
            throw new ValidationException("UserId must be greater than 0");
        }

        try {
            // Call ledger service to get transaction history
            String url = String.format("%s/ledger/history/%d", LEDGER_SERVICE_URL, userId);
            HttpHeaders headers = new HttpHeaders();
            headers.setBasicAuth("ledger", "ledger-password");
            
            HttpEntity<String> entity = new HttpEntity<>(headers);
            
            String response = restTemplate.exchange(
                URI.create(url),
                org.springframework.http.HttpMethod.GET,
                entity,
                String.class
            ).getBody();
            if (response == null) {
                return 0.0;
            }

            // Parse response and calculate balance
            double balance = parseAndCalculateBalance(response);
            
            logger.info("Calculated balance for user {}: {}", userId, balance);
            return balance;
        } catch (Exception e) {
            logger.error("Error calculating balance for user {}: {}", userId, e.getMessage(), e);
            throw new ValidationException("Failed to calculate balance: " + e.getMessage());
        }
    }

    /**
     * Parse ledger response and sum all transactions
     * Assumes ledger returns a list of LedgerEntry objects with amount field
     */
    private double parseAndCalculateBalance(String ledgerResponse) {
        
    if (ledgerResponse == null || ledgerResponse.isBlank()) {
        return 0.0;
    }

    try {
        List<Map<String, Object>> transactions =
            objectMapper.readValue(
                ledgerResponse,
                new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {}
            );

        double balance = 0.0;

        for (Map<String, Object> txn : transactions) {
            Object amountObj = txn.get("amount");
            if (amountObj != null) {
                balance += Double.parseDouble(amountObj.toString());
            }
        }

        return balance;

    } catch (Exception e) {
        logger.error("Error parsing ledger response: {}", e.getMessage(), e);
        throw new ValidationException("Failed to parse ledger response");
    }
}
    // private double parseAndCalculateBalance(String ledgerResponse) {
    //     if (ledgerResponse == null || ledgerResponse.isBlank()) {
    //         return 0.0;
    //     }

    //     try {
            
    //         // Simple JSON parsing - extract all "amount" values and sum them
    //         // In a production system, use Jackson ObjectMapper for proper JSON parsing
    //         double balance = 0.0;
            
    //         // For now, return 0 if no response
    //         // TODO: Properly parse JSON response from ledger service
    //         // This is a placeholder until you implement proper JSON serialization
            
    //         return balance;
    //     } catch (Exception e) {
    //         logger.error("Error parsing ledger response: {}", e.getMessage());
    //         return 0.0;
    //     }
    // }

    /**
     * Check if a user has sufficient balance for a transaction
     */
    public boolean hasSufficientBalance(Long userId, Double amount) {
        if (userId == null || userId <= 0) {
            throw new ValidationException("UserId must be greater than 0");
        }
        if (amount == null || amount <= 0) {
            throw new ValidationException("Amount must be greater than 0");
        }

        Double currentBalance = calculateBalance(userId);
        return currentBalance >= amount;
    }

    /**
     * Get balance summary for a user
     */
    public BalanceSummary getBalanceSummary(Long userId) {
        if (userId == null || userId <= 0) {
            throw new ValidationException("UserId must be greater than 0");
        }

        Double currentBalance = calculateBalance(userId);
        BalanceSummary summary = new BalanceSummary();
        summary.setUserId(userId);
        summary.setCurrentBalance(currentBalance);
        summary.setTimestamp(System.currentTimeMillis());

        return summary;
    }

    /**
     * DTO for balance summary
     */
    public static class BalanceSummary {
        private Long userId;
        private Double currentBalance;
        private Long timestamp;

        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }

        public Double getCurrentBalance() { return currentBalance; }
        public void setCurrentBalance(Double currentBalance) { this.currentBalance = currentBalance; }

        public Long getTimestamp() { return timestamp; }
        public void setTimestamp(Long timestamp) { this.timestamp = timestamp; }
    }
}
