package com.handlebar.soundboard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.IBinder;

/**
 * Keeps looping sounds (alarms especially) going with the screen off or the phone locked,
 * and puts a Stop button in the notification shade.
 */
public class SoundService extends Service {
    static final String ACT_HOLD = "com.handlebar.soundboard.HOLD";
    static final String ACT_RELEASE = "com.handlebar.soundboard.RELEASE";
    static final String ACT_STOP_ALL = "com.handlebar.soundboard.STOP_ALL";
    private static final String CHANNEL = "playing";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACT_HOLD.equals(a)) {
            foreground();
            return START_NOT_STICKY;
        }
        if (ACT_STOP_ALL.equals(a)) Engine.get(this).stopAll();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        return START_NOT_STICKY;
    }

    private void foreground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Sound playing", NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SoundService.class).setAction(ACT_STOP_ALL), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Sound playing")
                .setContentText("Tap Stop to silence everything.")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder((Icon) null, "Stop", stop).build())
                .build();
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
    }
}
