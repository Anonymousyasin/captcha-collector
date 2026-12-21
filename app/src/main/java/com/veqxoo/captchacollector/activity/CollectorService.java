// captcha-collector/app/src/main/java/com/veqxoo/captchacollector/activity/CollectorService.java
package com.veqxoo.captchacollector.activity;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

import com.veqxoo.captchacollector.R;

/** Keeps the collection process alive with a wake lock while the screen sleeps. */
public class CollectorService extends Service {

    private static final String CHANNEL = "collector";
    private static final int NOTIFICATION_ID = 41;

    private PowerManager.WakeLock wakeLock;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "Collector", NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(channel);

        Notification notification = new Notification.Builder(this, CHANNEL)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notification_collecting))
                .setSmallIcon(R.drawable.ic_launcher)
                .setOngoing(true)
                .build();
        startForeground(NOTIFICATION_ID, notification);

        PowerManager power = getSystemService(PowerManager.class);
        wakeLock = power.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "captchacollector:collect");
        wakeLock.acquire();

        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
