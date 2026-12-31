package com.bot.notificationservice;

import com.bot.notificationservice.model.NotificationEvent;
import com.bot.notificationservice.model.NotificationEvent.AndroidNotificationPayload;
import com.bot.notificationservice.model.NotificationEvent.AndroidPayload;
import com.bot.notificationservice.model.NotificationEvent.ApnsInnerPayload;
import com.bot.notificationservice.model.NotificationEvent.ApnsPayload;
import com.bot.notificationservice.model.NotificationEvent.ApsPayload;
import com.bot.notificationservice.model.NotificationEvent.FcmNotification;
import com.bot.notificationservice.model.NotificationEvent.NotificationMessagePayload;
import com.bot.notificationservice.services.PushNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.Message;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushNotificationServiceTest {

    private ObjectMapper objectMapper;
    private PushNotificationService service;
    private FirebaseMessaging mockMessaging;

    private static final String SAMPLE_PAYLOAD = """
            {
              "message": {
                "token": "eDMl8VadTkCLEA5yS7cUsJ:APA91bH74TnF1rERxQ3LyHUojFlnA4gCGe3Z75JBgK6l6hWGt0BvSJxiOSzvQRQc1kOPIdD_gPV6tzKXMG0IjXJgvmcb-SxNkstE3z3lCBEP0pjSTbKXK7A",
                "notification": {
                  "title": "New comment on your video",
                  "body": "Alex replied: \\"Great explanation on Kestrel binding!\\"",
                  "image": "https://cdn.example.com/notifications/thumb_123.jpg"
                },
                "data": {
                  "schemaVersion": "1",
                  "notificationId": "ntf_9f81c2e4-7b1a-4d2c-a123",
                  "eventType": "COMMENT_REPLY",
                  "category": "SOCIAL",
                  "priority": "high",
                  "isSilent": "false",
                  "createdAt": "1767169025000",
                  "title": "New comment on your video",
                  "subText": "EMSTUM Updates",
                  "body": "Alex replied: \\"Great explanation on Kestrel binding!\\"",
                  "avatarUrl": "https://cdn.example.com/avatars/alex.jpg",
                  "imageUrl": "https://cdn.example.com/notifications/thumb_123.jpg",
                  "actorId": "usr_4421",
                  "actorName": "Alex Sharma",
                  "channelId": "emstum_social",
                  "groupKey": "thread_post_889",
                  "unreadCount": "5",
                  "deepLink": "emstum://notifications/post/889?commentId=3102",
                  "route": "/notifications",
                  "entityType": "job_post",
                  "entityId": "889",
                  "metadata": "{\\"commentId\\":\\"3102\\",\\"isApplied\\":false}",
                  "actions": "[{\\"id\\":\\"REPLY\\",\\"label\\":\\"Reply\\",\\"type\\":\\"input\\"},{\\"id\\":\\"MARK_READ\\",\\"label\\":\\"Mark as read\\",\\"type\\":\\"background\\"}]"
                },
                "android": {
                  "priority": "HIGH",
                  "ttl": "86400s",
                  "collapse_key": "thread_post_889",
                  "notification": {
                    "channel_id": "emstum_social",
                    "tag": "thread_post_889",
                    "color": "#2B3B7D",
                    "sound": "default",
                    "notification_count": 5,
                    "visibility": "PRIVATE",
                    "image": "https://cdn.example.com/notifications/thumb_123.jpg",
                    "click_action": "FLUTTER_NOTIFICATION_CLICK"
                  }
                },
                "apns": {
                  "headers": {
                    "apns-priority": "10",
                    "apns-collapse-id": "thread_post_889",
                    "apns-expiration": "1767255425"
                  },
                  "payload": {
                    "aps": {
                      "alert": {
                        "title": "New comment on your video",
                        "subtitle": "EMSTUM Updates",
                        "body": "Alex replied: \\"Great explanation on Kestrel binding!\\""
                      },
                      "badge": 5,
                      "sound": "default",
                      "thread-id": "thread_post_889",
                      "category": "COMMENT_REPLY_ACTIONS",
                      "mutable-content": 1,
                      "content-available": 1
                    }
                  },
                  "fcm_options": {
                    "image": "https://cdn.example.com/notifications/thumb_123.jpg"
                  }
                }
              }
            }
            """;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        mockMessaging = mock(FirebaseMessaging.class);
        service = spy(new PushNotificationService());
        ReflectionTestUtils.setField(service, "objectMapper", objectMapper);
        doReturn(mockMessaging).when(service).getFirebaseMessaging(any());
    }

    @Test
    void deserializesAndBuildsExactUserPayloadWithoutError() throws Exception {
        NotificationEvent event = objectMapper.readValue(SAMPLE_PAYLOAD, NotificationEvent.class);

        assertNotNull(event.getMessage());
        assertEquals("HIGH", event.getMessage().getAndroid().getPriority());
        assertEquals("86400s", event.getMessage().getAndroid().getTtl());
        assertEquals("PRIVATE", event.getMessage().getAndroid().getNotification().getVisibility());
        assertEquals(5, event.getMessage().getAndroid().getNotification().getNotificationCount());
        assertEquals(Boolean.TRUE, event.getMessage().getApns().getPayload().getAps().getMutableContent());
        assertEquals(Boolean.TRUE, event.getMessage().getApns().getPayload().getAps().getContentAvailable());
        assertEquals("EMSTUM Updates", event.getMessage().getApns().getPayload().getAps().getAlert().getSubtitle());
        assertEquals("https://cdn.example.com/notifications/thumb_123.jpg",
                event.getMessage().getApns().getFcmOptions().getImage());

        Message firebaseMessage = service.createFirebaseMessage(event);
        assertNotNull(firebaseMessage);

        when(mockMessaging.send(any(Message.class))).thenReturn("projects/test/messages/12345");
        String result = service.processNotification(SAMPLE_PAYLOAD);
        assertEquals("projects/test/messages/12345", result);
        verify(mockMessaging).send(any(Message.class));
    }

    @Test
    void handlesTopicConditionAndMissingTarget() {
        NotificationEvent topicEvent = NotificationEvent.builder()
                .message(NotificationMessagePayload.builder().topic("emstum_all").build())
                .build();
        assertNotNull(service.createFirebaseMessage(topicEvent));

        NotificationEvent conditionEvent = NotificationEvent.builder()
                .message(NotificationMessagePayload.builder().condition("'emstum' in topics").build())
                .build();
        assertNotNull(service.createFirebaseMessage(conditionEvent));

        NotificationEvent noTarget = NotificationEvent.builder()
                .message(NotificationMessagePayload.builder()
                        .notification(FcmNotification.builder().title("No target").build())
                        .build())
                .build();
        assertNull(service.createFirebaseMessage(noTarget));
        assertNull(service.createFirebaseMessage(new NotificationEvent()));
    }

    @Test
    void skipsReservedDataKeysAndNullValuesAndHandlesInvalidOptionsGracefully() throws Exception {
        Map<String, String> data = new HashMap<>();
        data.put("validKey", "validValue");
        data.put("nullValue", null);
        data.put("from", "should-be-skipped");
        data.put("google.reserved", "should-be-skipped");
        data.put("gcm.reserved", "should-be-skipped");
        data.put("message_type", "should-be-skipped");
        data.put("isSilent", "true");

        NotificationEvent event = NotificationEvent.builder()
                .message(NotificationMessagePayload.builder()
                        .token("tok-1")
                        .notification(FcmNotification.builder()
                                .title("Ignored when silent")
                                .image("/relative/invalid.png")
                                .build())
                        .data(data)
                        .android(AndroidPayload.builder()
                                .priority("UNKNOWN")
                                .ttl("not-a-duration")
                                .notification(AndroidNotificationPayload.builder()
                                        .visibility("BOGUS")
                                        .image("relative/img.png")
                                        .build())
                                .build())
                        .apns(ApnsPayload.builder()
                                .headers(Map.of("apns-priority", "5"))
                                .payload(ApnsInnerPayload.builder()
                                        .aps(ApsPayload.builder()
                                                .contentAvailable(true)
                                                .mutableContent(false)
                                                .build())
                                        .build())
                                .build())
                        .build())
                .build();

        Message message = service.createFirebaseMessage(event);
        assertNotNull(message);
    }

    @Test
    void resolveAppIdFollowsPriorityOrder() {
        NotificationEvent withAppId = NotificationEvent.builder()
                .appId("emstum")
                .tenantId("tenant-1")
                .message(NotificationMessagePayload.builder().data(Map.of("appId", "from-data")).build())
                .build();
        assertEquals("emstum", service.resolveAppId(withAppId));

        NotificationEvent withTenantId = NotificationEvent.builder()
                .tenantId("tenant-1")
                .message(NotificationMessagePayload.builder().data(Map.of("appId", "from-data")).build())
                .build();
        assertEquals("tenant-1", service.resolveAppId(withTenantId));

        NotificationEvent withDataAppId = NotificationEvent.builder()
                .message(NotificationMessagePayload.builder().data(Map.of("applicationId", "from-data")).build())
                .build();
        assertEquals("from-data", service.resolveAppId(withDataAppId));

        assertEquals(FirebaseApp.DEFAULT_APP_NAME, service.resolveAppId(new NotificationEvent()));
    }

    @Test
    void processNotificationHandlesEmptyPlainTextMissingTargetAndBatch() throws Exception {
        assertEquals("skipped_empty_message", service.processNotification("   "));

        assertEquals("skipped_no_target", service.sendPushNotification(new NotificationEvent()));
        verify(mockMessaging, never()).send(any(Message.class));

        when(mockMessaging.send(any(Message.class))).thenReturn("fallback-id");
        assertEquals("fallback-id", service.processNotification("Plain text notice"));

        BatchResponse batchResponse = mock(BatchResponse.class);
        when(batchResponse.getSuccessCount()).thenReturn(2);
        when(batchResponse.getFailureCount()).thenReturn(0);
        when(mockMessaging.sendEach(anyList())).thenReturn(batchResponse);

        String batchJson = """
                [
                  {
                    "appId": "emstum",
                    "message": {
                      "topic": "tA",
                      "notification": { "title": "A", "body": "Body A" }
                    }
                  },
                  {
                    "appId": "emstum",
                    "message": {
                      "token": "tok-b",
                      "notification": { "title": "B", "body": "Body B" }
                    }
                  }
                ]
                """;
        String batchResult = service.processNotification(batchJson);
        assertTrue(batchResult.contains("2 succeeded"));
    }

    @Test
    void deserializesBooleanApnsFlagsAndCustomApnsData() throws Exception {
        String json = """
                {
                  "message": {
                    "token": "tok-bool",
                    "apns": {
                      "payload": {
                        "aps": {
                          "mutable-content": false,
                          "content-available": "1"
                        },
                        "customKey": "customVal"
                      }
                    }
                  }
                }
                """;

        NotificationEvent event = objectMapper.readValue(json, NotificationEvent.class);
        assertEquals(Boolean.FALSE, event.getMessage().getApns().getPayload().getAps().getMutableContent());
        assertEquals(Boolean.TRUE, event.getMessage().getApns().getPayload().getAps().getContentAvailable());
        assertEquals("customVal", event.getMessage().getApns().getPayload().getCustomData().get("customKey"));
        assertNotNull(service.createFirebaseMessage(event));
    }
}
