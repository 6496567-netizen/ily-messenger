package ru.ily.messenger;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;

import androidx.core.app.NotificationCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

public class IlyFcmService extends FirebaseMessagingService {

    @Override
    public void onNewToken(String token) {
        IlyApi.registerPush(this, token);
    }

    @Override
    public void onMessageReceived(RemoteMessage msg) {
        IlyApi.channel(this);
        Map<String, String> d = msg.getData();
        String title = d.get("title");
        String body = d.get("body");
        String url = d.get("url");
        String tag = d.get("tag");
        String unread = d.get("unread");

        if ((title == null || title.length() == 0) && msg.getNotification() != null) {
            title = msg.getNotification().getTitle();
        }
        if ((body == null || body.length() == 0) && msg.getNotification() != null) {
            body = msg.getNotification().getBody();
        }
        if (title == null || title.length() == 0) title = "Клуб ILY";
        if (body == null) body = "Новое сообщение";
        if (url == null) url = "";
        if (tag == null || tag.length() == 0) tag = "ily-" + System.currentTimeMillis();

        int count = 0;
        try {
            if (unread != null) count = Integer.parseInt(unread);
        } catch (Throwable ignored) {
        }

        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("url", url);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, (int) System.currentTimeMillis(), i, flags);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, IlyApi.CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setColor(Color.parseColor("#D4AF37"))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVibrate(new long[]{0, 220, 110, 220})
                .setContentIntent(pi);
        if (count > 0) b.setNumber(count);

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(tag, 1001, b.build());

        MainActivity.forwardPush(title, body, url);
    }
}
