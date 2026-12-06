package com.quotexpro.signal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps the Quotex Pro Signal Auto-Trader (2x MTG) scheduler alive and
 * prevents Android from throttling WebView timers during scheduled slots.
 */
public class AutoTraderForegroundService extends Service {

    public static final String CHANNEL_ID = "quotex_pro_autotrader_channel";
    public static final int NOTIFICATION_ID = 20261;
    public static final String EXTRA_STATUS = "status_text";

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String status = "Auto-Trader (2x MTG) চলছে — শিডিউল মনিটরিং চালু";
        if (intent != null && intent.hasExtra(EXTRA_STATUS)) {
            String s = intent.getStringExtra(EXTRA_STATUS);
            if (s != null && !s.trim().isEmpty()) {
                status = s;
            }
        }

        Notification notification = buildNotification(status);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception ignored) {
            // Fallback gracefully if notification permission was denied
        }
        return START_STICKY;
    }

    private Notification buildNotification(String statusText) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, openIntent, piFlags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder
                .setContentTitle("Quotex Pro Signal (2x MTG)")
                .setContentText(statusText)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "Auto-Trader Engine",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setDescription("Keeps Scheduled Auto-Trader (2x MTG) accurate while running.");
                nm.createNotificationChannel(ch);
            }
        }
    }

    @Override
    public void onDestroy() {
        try {
            stopForeground(true);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
