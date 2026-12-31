package com.bot.notificationservice.services;

import com.bot.notificationservice.model.NotificationEvent;
import com.bot.notificationservice.model.NotificationEvent.AndroidNotificationPayload;
import com.bot.notificationservice.model.NotificationEvent.AndroidPayload;
import com.bot.notificationservice.model.NotificationEvent.ApnsFcmOptionsPayload;
import com.bot.notificationservice.model.NotificationEvent.ApnsInnerPayload;
import com.bot.notificationservice.model.NotificationEvent.ApnsPayload;
import com.bot.notificationservice.model.NotificationEvent.ApsAlertPayload;
import com.bot.notificationservice.model.NotificationEvent.ApsPayload;
import com.bot.notificationservice.model.NotificationEvent.FcmNotification;
import com.bot.notificationservice.model.NotificationEvent.NotificationMessagePayload;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fierhub.service.FierhubService;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.ApnsConfig;
import com.google.firebase.messaging.ApnsFcmOptions;
import com.google.firebase.messaging.Aps;
import com.google.firebase.messaging.ApsAlert;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.InvalidParameterException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Service
public class PushNotificationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(PushNotificationService.class);
    public static final String DEFAULT_APP = FirebaseApp.DEFAULT_APP_NAME;

    private final Map<String, FirebaseMessaging> messagingMap = new ConcurrentHashMap<>();

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired(required = false)
    @Qualifier("notificationExecutor")
    private Executor notificationExecutor;

    @Autowired
    FierhubService fierhubService;

    @PostConstruct
    private void initializeDefaultFirebase() {
        try {
            LOGGER.info("Initializing default Firebase application at startup...");
            getFirebaseMessaging(DEFAULT_APP);
        } catch (Exception ex) {
            LOGGER.warn("Default Firebase initialization at startup deferred: {}", ex.getMessage());
        }
    }

    /**
     * Retrieves an existing FirebaseMessaging instance for the target app,
     * or initializes a new named FirebaseApp dynamically and caches it.
     */
    public FirebaseMessaging getFirebaseMessaging(String appName) {
        String targetApp = (appName == null || appName.isBlank()) ? DEFAULT_APP : appName.trim();
        FirebaseMessaging messaging = messagingMap.get(targetApp);
        if (messaging != null) {
            return messaging;
        }

        synchronized (this) {
            messaging = messagingMap.get(targetApp);
            if (messaging != null) {
                return messaging;
            }

            messaging = initFirebaseMessaging(targetApp);
            messagingMap.put(targetApp, messaging);
            return messaging;
        }
    }

    private FirebaseMessaging initFirebaseMessaging(String appName) {
        for (FirebaseApp existingApp : FirebaseApp.getApps()) {
            if (existingApp.getName().equals(appName)) {
                LOGGER.info("Found existing FirebaseApp instance for [{}]. Reusing.", appName);
                return FirebaseMessaging.getInstance(existingApp);
            }
        }

        try {
            InputStream serviceAccountStream = loadServiceAccountStream(appName);
            if (serviceAccountStream == null) {
                if (!DEFAULT_APP.equals(appName)) {
                    LOGGER.warn("No credentials configured for application [{}]. Falling back to DEFAULT FirebaseApp.", appName);
                    return getFirebaseMessaging(DEFAULT_APP);
                }
                throw new IllegalStateException("Credentials missing for application: " + appName);
            }

            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(serviceAccountStream))
                    .build();

            FirebaseApp app;
            if (DEFAULT_APP.equals(appName)) {
                app = FirebaseApp.initializeApp(options);
            } else {
                app = FirebaseApp.initializeApp(options, appName);
            }

            LOGGER.info("Firebase application [{}] initialized successfully.", appName);
            return FirebaseMessaging.getInstance(app);
        } catch (Exception ex) {
            LOGGER.error("Failed to initialize Firebase for application [{}]: {}", appName, ex.getMessage());
            throw new RuntimeException("Failed to initialize Firebase for application: " + appName, ex);
        }
    }

    private InputStream loadServiceAccountStream(String appName) throws Exception {
        String rawJson = getServiceAccountJson(appName);
        if (rawJson != null && !rawJson.isBlank()) {
            LOGGER.info("Loaded raw JSON service account for app [{}] via FierhubService.", appName);
            return new ByteArrayInputStream(rawJson.getBytes(StandardCharsets.UTF_8));
        }

        Map<String, Object> serviceAccountMap = new HashMap<>();
        serviceAccountMap.put("type", getServiceAccountKey(appName, "type", "service_account"));
        serviceAccountMap.put("project_id", getServiceAccountKey(appName, "project_id", null));
        serviceAccountMap.put("private_key_id", getServiceAccountKey(appName, "private_key_id", null));
        serviceAccountMap.put("private_key", getServiceAccountKey(appName, "private_key", null));
        serviceAccountMap.put("client_email", getServiceAccountKey(appName, "client_email", null));
        serviceAccountMap.put("client_id", getServiceAccountKey(appName, "client_id", null));
        serviceAccountMap.put("auth_uri", getServiceAccountKey(appName, "auth_uri", "https://accounts.google.com/o/oauth2/auth"));
        serviceAccountMap.put("token_uri", getServiceAccountKey(appName, "token_uri", "https://oauth2.googleapis.com/token"));
        serviceAccountMap.put("auth_provider_x509_cert_url", getServiceAccountKey(appName, "auth_provider_x509_cert_url", "https://www.googleapis.com/oauth2/v1/certs"));
        serviceAccountMap.put("client_x509_cert_url", getServiceAccountKey(appName, "client_x509_cert_url", null));
        serviceAccountMap.put("universe_domain", getServiceAccountKey(appName, "universe_domain", "googleapis.com"));

        String privateKey = (String) serviceAccountMap.get("private_key");
        if (privateKey != null && !privateKey.trim().isEmpty()) {
            if (privateKey.contains("\\n")) {
                serviceAccountMap.put("private_key", privateKey.replace("\\n", "\n"));
            }
            byte[] jsonBytes = objectMapper.writeValueAsBytes(serviceAccountMap);
            LOGGER.info("Loaded Firebase credentials for app [{}] via FierhubService configuration.", appName);
            return new ByteArrayInputStream(jsonBytes);
        }

        if (DEFAULT_APP.equals(appName)) {
            LOGGER.warn("Firebase private_key not found in FierhubService for [DEFAULT]. Falling back to serviceAccountKey.json");
            return PushNotificationService.class.getClassLoader().getResourceAsStream("serviceAccountKey.json");
        }

        return null;
    }

    private String getServiceAccountJson(String appName) {
        if (!DEFAULT_APP.equals(appName)) {
            String json = fierhubService.getConfiguration(appName + ".firebase.service-account", String.class);
            if (json == null || json.isBlank()) {
                json = fierhubService.getConfiguration("firebase." + appName + ".service-account", String.class);
            }
            if (json == null || json.isBlank()) {
                json = fierhubService.getConfiguration(appName + ".service-account", String.class);
            }
            if (json != null && !json.isBlank()) {
                return json;
            }
        }
        String json = fierhubService.getConfiguration("firebase.service-account", String.class);
        if (json == null || json.isBlank()) {
            json = fierhubService.getConfiguration("service-account", String.class);
        }
        return json;
    }

    private String getServiceAccountKey(String appName, String key, String defaultValue) {
        String value = null;
        if (!DEFAULT_APP.equals(appName)) {
            value = fierhubService.getConfiguration(appName + "." + key, String.class);
            if (value == null || value.trim().isEmpty()) {
                throw new InvalidParameterException("Service account detail not found for: " + appName + "." + key);
            }
        }

        return value;
    }

    public String resolveAppId(NotificationEvent model) {
        if (model == null) {
            return DEFAULT_APP;
        }
        if (isNonBlank(model.getAppId())) {
            return model.getAppId().trim();
        }
        if (isNonBlank(model.getTenantId())) {
            return model.getTenantId().trim();
        }
        NotificationMessagePayload payload = model.getMessage();
        if (payload != null && payload.getData() != null && !payload.getData().isEmpty()) {
            String candidate = payload.getData().get("appId");
            if (!isNonBlank(candidate)) {
                candidate = payload.getData().get("applicationId");
            }
            if (!isNonBlank(candidate)) {
                candidate = payload.getData().get("tenantId");
            }
            if (isNonBlank(candidate)) {
                return candidate.trim();
            }
        }
        return DEFAULT_APP;
    }

    public String processNotification(String kafkaMessage) throws Exception {
        LOGGER.info("Processing consumed Kafka message: {}", kafkaMessage);
        if (kafkaMessage == null || kafkaMessage.isBlank()) {
            LOGGER.warn("Received empty or null Kafka message, skipping notification.");
            return "skipped_empty_message";
        }

        String trimmed = kafkaMessage.trim();
        NotificationEvent model;
        try {
            if (trimmed.startsWith("[")) {
                List<NotificationEvent> list = objectMapper.readValue(
                        trimmed,
                        new TypeReference<List<NotificationEvent>>() {
                        }
                );
                return sendPushNotificationBatch(list);
            } else if (trimmed.startsWith("{")) {
                model = objectMapper.readValue(trimmed, NotificationEvent.class);
            } else {
                model = buildFallbackEvent(kafkaMessage);
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to parse message as JSON: {}. Using fallback model.", e.getMessage());
            model = buildFallbackEvent(kafkaMessage);
        }

        return sendPushNotification(model);
    }

    public String sendPushNotificationBatch(List<NotificationEvent> list) {
        if (list == null || list.isEmpty()) {
            return "empty_batch";
        }

        LOGGER.info("Processing batch of {} notification event(s) in parallel", list.size());
        Executor executor = notificationExecutor != null ? notificationExecutor : ForkJoinPool.commonPool();

        Map<String, List<NotificationEvent>> groupedByApp = list.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(this::resolveAppId));

        int batchSize = 500;
        AtomicInteger totalMessages = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);
        AtomicInteger skippedEvents = new AtomicInteger(0);

        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (Map.Entry<String, List<NotificationEvent>> entry : groupedByApp.entrySet()) {
            String appId = entry.getKey();
            List<NotificationEvent> appEvents = entry.getValue();

            List<Message> allMessages = new ArrayList<>();
            for (NotificationEvent item : appEvents) {
                try {
                    Message built = createFirebaseMessage(item);
                    if (built == null) {
                        skippedEvents.incrementAndGet();
                    } else {
                        allMessages.add(built);
                    }
                } catch (Exception ex) {
                    failureCount.incrementAndGet();
                    LOGGER.error("Failed to build Firebase message for app [{}]: {}", appId, ex.getMessage());
                }
            }

            if (allMessages.isEmpty()) {
                continue;
            }

            FirebaseMessaging messaging = getFirebaseMessaging(appId);
            totalMessages.addAndGet(allMessages.size());

            for (int i = 0; i < allMessages.size(); i += batchSize) {
                List<Message> subBatch = allMessages.subList(i, Math.min(i + batchSize, allMessages.size()));
                futures.add(CompletableFuture.runAsync(() -> {
                    try {
                        BatchResponse response = messaging.sendEach(subBatch);
                        successCount.addAndGet(response.getSuccessCount());
                        failureCount.addAndGet(response.getFailureCount());
                        if (response.getFailureCount() > 0) {
                            LOGGER.warn("Firebase batch for app [{}] finished with {} successes and {} failures out of {} messages",
                                    appId, response.getSuccessCount(), response.getFailureCount(), subBatch.size());
                        }
                    } catch (Exception ex) {
                        failureCount.addAndGet(subBatch.size());
                        LOGGER.error("Failed to send Firebase batch of {} messages for app [{}]: {}",
                                subBatch.size(), appId, ex.getMessage(), ex);
                    }
                }, executor));
            }
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        LOGGER.info("Parallel notification batch completed across {} app(s): {} event(s) -> {}/{} message(s) sent ({} failed, {} event(s) skipped)",
                groupedByApp.size(), list.size(), successCount.get(), totalMessages.get(), failureCount.get(), skippedEvents.get());

        return String.format("Processed batch of %d event(s) (%d message(s)) across %d app(s): %d succeeded, %d failed, %d skipped",
                list.size(), totalMessages.get(), groupedByApp.size(), successCount.get(), failureCount.get(), skippedEvents.get());
    }

    public Message createFirebaseMessage(NotificationEvent event) {
        if (event == null || event.getMessage() == null) {
            LOGGER.warn("NotificationEvent or its 'message' payload is null. Skipping push notification.");
            return null;
        }

        NotificationMessagePayload payload = event.getMessage();
        Message.Builder messageBuilder = Message.builder();

        // Target (FCM requires exactly one of token, topic, or condition)
        if (isNonBlank(payload.getToken())) {
            messageBuilder.setToken(payload.getToken().trim());
        } else if (isNonBlank(payload.getTopic())) {
            messageBuilder.setTopic(payload.getTopic().trim());
        } else if (isNonBlank(payload.getCondition())) {
            messageBuilder.setCondition(payload.getCondition().trim());
        } else {
            LOGGER.warn("Notification message has no token, topic, or condition. Skipping push notification.");
            return null;
        }

        Map<String, String> data = payload.getData();
        boolean isSilent = data != null && "true".equalsIgnoreCase(data.get("isSilent"));

        // Top-level FCM notification
        if (!isSilent && payload.getNotification() != null) {
            Notification notification = buildNotification(payload.getNotification());
            if (notification != null) {
                messageBuilder.setNotification(notification);
            }
        }

        // Data payload (FCM requires non-null String values and forbids reserved keys)
        if (data != null && !data.isEmpty()) {
            data.forEach((k, v) -> {
                if (k == null || k.isBlank() || v == null) {
                    return;
                }
                if (isReservedDataKey(k)) {
                    LOGGER.warn("Skipping reserved FCM data key '{}'.", k);
                    return;
                }
                messageBuilder.putData(k, v);
            });
        }

        // Android config
        if (payload.getAndroid() != null) {
            messageBuilder.setAndroidConfig(buildAndroidConfig(payload.getAndroid(), isSilent));
        }

        // APNs config
        if (payload.getApns() != null) {
            messageBuilder.setApnsConfig(buildApnsConfig(payload.getApns(), isSilent));
        }

        return messageBuilder.build();
    }

    public String sendPushNotification(NotificationEvent event) throws Exception {
        if (event == null) {
            throw new IllegalArgumentException("NotificationEvent cannot be null");
        }

        Message message = createFirebaseMessage(event);
        if (message == null) {
            return "skipped_no_target";
        }

        String targetApp = resolveAppId(event);
        FirebaseMessaging messaging = getFirebaseMessaging(targetApp);

        String response = messaging.send(message);
        LOGGER.info("Successfully sent push notification [app: {}]: {}", targetApp, response);
        return response;
    }

    private Notification buildNotification(FcmNotification notificationPayload) {
        String title = notificationPayload.getTitle();
        String body = notificationPayload.getBody();
        String image = resolveValidHttpUrl(notificationPayload.getImage(), "notification.image");

        if (!isNonBlank(title) && !isNonBlank(body) && image == null) {
            return null;
        }

        Notification.Builder builder = Notification.builder();
        if (isNonBlank(title)) {
            builder.setTitle(title);
        }
        if (isNonBlank(body)) {
            builder.setBody(body);
        }
        if (image != null) {
            builder.setImage(image);
        }
        return builder.build();
    }

    private AndroidConfig buildAndroidConfig(AndroidPayload android, boolean isSilent) {
        AndroidConfig.Builder builder = AndroidConfig.builder();

        if (isNonBlank(android.getPriority())) {
            if ("HIGH".equalsIgnoreCase(android.getPriority().trim())) {
                builder.setPriority(AndroidConfig.Priority.HIGH);
            } else if ("NORMAL".equalsIgnoreCase(android.getPriority().trim())) {
                builder.setPriority(AndroidConfig.Priority.NORMAL);
            } else {
                LOGGER.warn("Unrecognized android.priority '{}'; omitting.", android.getPriority());
            }
        }

        Long ttlMillis = parseTtlMillis(android.getTtl());
        if (ttlMillis != null) {
            builder.setTtl(ttlMillis);
        }

        if (isNonBlank(android.getCollapseKey())) {
            builder.setCollapseKey(android.getCollapseKey().trim());
        }

        if (!isSilent && android.getNotification() != null) {
            AndroidNotification androidNotification = buildAndroidNotification(android.getNotification());
            if (androidNotification != null) {
                builder.setNotification(androidNotification);
            }
        }

        return builder.build();
    }

    private AndroidNotification buildAndroidNotification(AndroidNotificationPayload payload) {
        AndroidNotification.Builder builder = AndroidNotification.builder();
        boolean hasField = false;

        if (isNonBlank(payload.getChannelId())) {
            builder.setChannelId(payload.getChannelId().trim());
            hasField = true;
        }
        if (isNonBlank(payload.getTag())) {
            builder.setTag(payload.getTag().trim());
            hasField = true;
        }
        if (isNonBlank(payload.getColor())) {
            builder.setColor(payload.getColor().trim());
            hasField = true;
        }
        if (isNonBlank(payload.getSound())) {
            builder.setSound(payload.getSound().trim());
            hasField = true;
        }
        if (payload.getNotificationCount() != null) {
            builder.setNotificationCount(payload.getNotificationCount());
            hasField = true;
        }
        if (isNonBlank(payload.getVisibility())) {
            AndroidNotification.Visibility visibility = parseVisibility(payload.getVisibility());
            if (visibility != null) {
                builder.setVisibility(visibility);
                hasField = true;
            }
        }
        String image = resolveValidHttpUrl(payload.getImage(), "android.notification.image");
        if (image != null) {
            builder.setImage(image);
            hasField = true;
        }
        if (isNonBlank(payload.getClickAction())) {
            builder.setClickAction(payload.getClickAction().trim());
            hasField = true;
        }

        return hasField ? builder.build() : null;
    }

    private ApnsConfig buildApnsConfig(ApnsPayload apns, boolean isSilent) {
        ApnsConfig.Builder builder = ApnsConfig.builder();

        Map<String, String> headers = new HashMap<>();
        if (apns.getHeaders() != null) {
            apns.getHeaders().forEach((k, v) -> {
                if (isNonBlank(k) && v != null) {
                    headers.put(k, v);
                }
            });
        }

        ApnsInnerPayload innerPayload = apns.getPayload();
        if (innerPayload != null) {
            if (innerPayload.getAps() != null) {
                ApsPayload apsPayload = innerPayload.getAps();
                Aps aps = buildAps(apsPayload, isSilent);
                builder.setAps(aps);

                // Ensure APNs push type header is set if caller omitted it
                if (!headers.containsKey("apns-push-type")) {
                    boolean hasAlertContent = !isSilent && (apsPayload.getAlert() != null
                            || apsPayload.getBadge() != null
                            || isNonBlank(apsPayload.getSound()));
                    if (hasAlertContent) {
                        headers.put("apns-push-type", "alert");
                    } else if (Boolean.TRUE.equals(apsPayload.getContentAvailable())) {
                        headers.put("apns-push-type", "background");
                    }
                }
            }

            if (innerPayload.getCustomData() != null && !innerPayload.getCustomData().isEmpty()) {
                builder.putAllCustomData(innerPayload.getCustomData());
            }
        }

        if (!headers.isEmpty()) {
            builder.putAllHeaders(headers);
        }

        ApnsFcmOptionsPayload fcmOptions = apns.getFcmOptions();
        if (fcmOptions != null) {
            String image = resolveValidHttpUrl(fcmOptions.getImage(), "apns.fcm_options.image");
            if (image != null) {
                builder.setFcmOptions(ApnsFcmOptions.builder().setImage(image).build());
            }
        }

        return builder.build();
    }

    private Aps buildAps(ApsPayload apsPayload, boolean isSilent) {
        Aps.Builder builder = Aps.builder();

        if (!isSilent && apsPayload.getAlert() != null) {
            ApsAlertPayload alertPayload = apsPayload.getAlert();
            if (isNonBlank(alertPayload.getTitle())
                    || isNonBlank(alertPayload.getSubtitle())
                    || isNonBlank(alertPayload.getBody())) {
                ApsAlert.Builder alertBuilder = ApsAlert.builder();
                if (isNonBlank(alertPayload.getTitle())) {
                    alertBuilder.setTitle(alertPayload.getTitle());
                }
                if (isNonBlank(alertPayload.getSubtitle())) {
                    alertBuilder.setSubtitle(alertPayload.getSubtitle());
                }
                if (isNonBlank(alertPayload.getBody())) {
                    alertBuilder.setBody(alertPayload.getBody());
                }
                builder.setAlert(alertBuilder.build());
            }
        }

        if (apsPayload.getBadge() != null) {
            builder.setBadge(apsPayload.getBadge());
        }
        if (!isSilent && isNonBlank(apsPayload.getSound())) {
            builder.setSound(apsPayload.getSound().trim());
        }
        if (isNonBlank(apsPayload.getThreadId())) {
            builder.setThreadId(apsPayload.getThreadId().trim());
        }
        if (isNonBlank(apsPayload.getCategory())) {
            builder.setCategory(apsPayload.getCategory().trim());
        }
        if (apsPayload.getMutableContent() != null) {
            builder.setMutableContent(apsPayload.getMutableContent());
        }
        if (apsPayload.getContentAvailable() != null) {
            builder.setContentAvailable(apsPayload.getContentAvailable());
        }

        return builder.build();
    }

    private Long parseTtlMillis(String ttl) {
        if (!isNonBlank(ttl)) {
            return null;
        }
        String normalized = ttl.trim();
        if (normalized.endsWith("s") || normalized.endsWith("S")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        try {
            double seconds = Double.parseDouble(normalized);
            if (seconds < 0) {
                LOGGER.warn("Negative android.ttl '{}'; omitting.", ttl);
                return null;
            }
            return Math.round(seconds * 1000.0);
        } catch (NumberFormatException ex) {
            LOGGER.warn("Invalid android.ttl '{}'; omitting.", ttl);
            return null;
        }
    }

    private AndroidNotification.Visibility parseVisibility(String visibility) {
        return switch (visibility.trim().toUpperCase()) {
            case "PRIVATE" -> AndroidNotification.Visibility.PRIVATE;
            case "PUBLIC" -> AndroidNotification.Visibility.PUBLIC;
            case "SECRET" -> AndroidNotification.Visibility.SECRET;
            default -> {
                LOGGER.warn("Unrecognized android.notification.visibility '{}'; omitting.", visibility);
                yield null;
            }
        };
    }

    private String resolveValidHttpUrl(String url, String fieldName) {
        if (!isNonBlank(url)) {
            return null;
        }
        String trimmed = url.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        LOGGER.warn("Field '{}' has non-HTTP(S) URL '{}'; omitting from FCM payload.", fieldName, trimmed);
        return null;
    }

    private boolean isReservedDataKey(String key) {
        String lower = key.toLowerCase();
        return "from".equals(lower)
                || "message_type".equals(lower)
                || lower.startsWith("google.")
                || lower.startsWith("gcm.");
    }

    private NotificationEvent buildFallbackEvent(String rawMessage) {
        return NotificationEvent.builder()
                .message(NotificationMessagePayload.builder()
                        .topic("all")
                        .notification(FcmNotification.builder()
                                .title("New Notification")
                                .body(rawMessage)
                                .build())
                        .build())
                .build();
    }

    private boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
