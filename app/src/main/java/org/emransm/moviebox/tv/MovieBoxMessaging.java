package org.emransm.moviebox.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/**
 * Instant update push for Android TV. The app subscribes to the "updates" topic;
 * the release server broadcasts to /topics/updates on every new build. On receipt
 * we post a notification; opening the app runs the existing checkUpdates() flow and
 * shows the on-screen update dialog. Topic fan-out reaches every install with no
 * per-device token storage.
 */
public final class MovieBoxMessaging extends FirebaseMessagingService {
    static final String TOPIC = "updates-tv";
    static final String CHANNEL = "moviebox-updates";
    static final String EXTRA_CHECK = "moviebox_check_update";
    private static final int NOTIFICATION_ID = 42001;

    static void subscribe() {
        try { FirebaseMessaging.getInstance().subscribeToTopic(TOPIC); } catch (Throwable ignored) {}
    }

    @Override public void onNewToken(String token) { subscribe(); }

    @Override public void onMessageReceived(RemoteMessage message) {
        String title = "MovieBox update available";
        String body = "Open MovieBox to update to the latest version.";
        Map<String, String> data = message.getData();
        if (data != null) {
            if (data.get("title") != null) title = data.get("title");
            if (data.get("body") != null) body = data.get("body");
        }
        if (message.getNotification() != null) {
            if (message.getNotification().getTitle() != null) title = message.getNotification().getTitle();
            if (message.getNotification().getBody() != null) body = message.getNotification().getBody();
        }
        notifyUpdate(this, title, body);
    }

    static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL, "App updates", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Notifies you when a new MovieBox version is available.");
            manager.createNotificationChannel(channel);
        }
    }

    static void notifyUpdate(Context context, String title, String body) {
        ensureChannel(context);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;

        Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (open == null) open = new Intent();
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_CHECK, true);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pending = PendingIntent.getActivity(context, 0, open, flags);

        Notification notification = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.logo_obsidian)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }
}
