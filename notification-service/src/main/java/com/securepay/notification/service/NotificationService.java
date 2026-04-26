package com.securepay.notification.service;

import com.securepay.notification.model.NotificationEvent;
import com.securepay.notification.repository.NotificationRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class NotificationService {
    private final NotificationRepository notificationRepository;
    private final String internalSecret;

    public NotificationService(NotificationRepository notificationRepository, org.springframework.core.env.Environment environment) {
        this.notificationRepository = notificationRepository;
        this.internalSecret = environment.getProperty("INTERNAL_SECRET", "secret-key");
    }

    public void validateSecret(String secret) {
        if (!internalSecret.equals(secret)) {
            throw new SecurityException("Invalid internal secret");
        }
    }

    public void sendNotification(Map<String, Object> payload) {
        Long userId = ((Number) payload.get("userId")).longValue();
        String message = (String) payload.get("message");
        NotificationEvent event = new NotificationEvent(userId, message);
        notificationRepository.save(event);
    }

    public List<NotificationEvent> getNotifications(Long userId) {
        return notificationRepository.findByUserId(userId);
    }
}
