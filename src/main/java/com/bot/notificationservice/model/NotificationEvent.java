package com.bot.notificationservice.model;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class NotificationEvent {
    // Optional multi-app routing (not required in FCM payload)
    @JsonProperty("appId")
    private String appId;

    @JsonProperty("tenantId")
    private String tenantId;

    @JsonProperty("message")
    private NotificationMessagePayload message;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class NotificationMessagePayload {
        @JsonProperty("token")
        private String token;

        @JsonProperty("topic")
        private String topic;

        @JsonProperty("condition")
        private String condition;

        @JsonProperty("notification")
        private FcmNotification notification;

        @Builder.Default
        @JsonProperty("data")
        private Map<String, String> data = new HashMap<>();

        @JsonProperty("android")
        private AndroidPayload android;

        @JsonProperty("apns")
        private ApnsPayload apns;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FcmNotification {
        @JsonProperty("title")
        private String title;

        @JsonProperty("body")
        private String body;

        @JsonProperty("image")
        private String image;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AndroidPayload {
        @JsonProperty("priority")
        private String priority;

        @JsonProperty("ttl")
        private String ttl;

        @JsonProperty("collapse_key")
        private String collapseKey;

        @JsonProperty("notification")
        private AndroidNotificationPayload notification;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AndroidNotificationPayload {
        @JsonProperty("channel_id")
        private String channelId;

        @JsonProperty("tag")
        private String tag;

        @JsonProperty("color")
        private String color;

        @JsonProperty("sound")
        private String sound;

        @JsonProperty("notification_count")
        private Integer notificationCount;

        @JsonProperty("visibility")
        private String visibility;

        @JsonProperty("image")
        private String image;

        @JsonProperty("click_action")
        private String clickAction;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApnsPayload {
        @Builder.Default
        @JsonProperty("headers")
        private Map<String, String> headers = new HashMap<>();

        @JsonProperty("payload")
        private ApnsInnerPayload payload;

        @JsonProperty("fcm_options")
        private ApnsFcmOptionsPayload fcmOptions;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApnsInnerPayload {
        @JsonProperty("aps")
        private ApsPayload aps;

        @Builder.Default
        private Map<String, Object> customData = new HashMap<>();

        @JsonAnySetter
        public void putCustomData(String key, Object value) {
            if (this.customData == null) {
                this.customData = new HashMap<>();
            }
            this.customData.put(key, value);
        }

        @JsonAnyGetter
        public Map<String, Object> getCustomData() {
            return this.customData;
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApsPayload {
        @JsonProperty("alert")
        private ApsAlertPayload alert;

        @JsonProperty("badge")
        private Integer badge;

        @JsonProperty("sound")
        private String sound;

        @JsonProperty("thread-id")
        private String threadId;

        @JsonProperty("category")
        private String category;

        @JsonProperty("mutable-content")
        @JsonDeserialize(using = IntOrBooleanDeserializer.class)
        private Boolean mutableContent;

        @JsonProperty("content-available")
        @JsonDeserialize(using = IntOrBooleanDeserializer.class)
        private Boolean contentAvailable;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApsAlertPayload {
        @JsonProperty("title")
        private String title;

        @JsonProperty("subtitle")
        private String subtitle;

        @JsonProperty("body")
        private String body;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApnsFcmOptionsPayload {
        @JsonProperty("image")
        private String image;
    }

    /**
     * Deserializes APNs flags like "mutable-content" and "content-available"
     * from either numeric (1/0) or boolean (true/false) JSON values.
     */
    public static class IntOrBooleanDeserializer extends JsonDeserializer<Boolean> {
        @Override
        public Boolean deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            return switch (parser.currentToken()) {
                case VALUE_TRUE -> Boolean.TRUE;
                case VALUE_FALSE -> Boolean.FALSE;
                case VALUE_NUMBER_INT -> parser.getIntValue() != 0;
                case VALUE_STRING -> {
                    String text = parser.getText().trim();
                    if ("1".equals(text) || "true".equalsIgnoreCase(text)) {
                        yield Boolean.TRUE;
                    }
                    if ("0".equals(text) || "false".equalsIgnoreCase(text)) {
                        yield Boolean.FALSE;
                    }
                    yield null;
                }
                default -> null;
            };
        }
    }
}
