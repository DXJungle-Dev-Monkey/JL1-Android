package nl.dxjungle.jl1;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Keeps the Monkey Talkie Bluetooth link alive while the phone
 * screen is off (v0.2.9). The BLE connection and FerriteClient
 * session live in MainActivity; this foreground service (type
 * connectedDevice) raises the process importance so Android does
 * not kill it in the background, shows the persistent DX Jungle
 * notification (tap = open app, Disconnect action), and holds a
 * partial wake lock while connected.
 *
 * The wake lock is genuinely needed here, not decoration: the
 * radio stops event-log pushes after 10 s without a request, so
 * the SUBSCRIBE renew must run every 8 s. In Doze, Handler timers
 * are deferred and the CPU sleeps between them, which would let
 * the subscription lapse and silently miss JL1 messages. The lock
 * is released as soon as the service stops (disconnect, mode
 * switch, or the user closing the app).
 *
 * Started only from the foreground, when the user taps a device to
 * connect (Android 14 foreground-service rules). Audio mode never
 * starts it. By DX Jungle — dxjungle.nl.
 *
 * Background robustness (2026-12-25): status/unread refreshes used
 * to call startForegroundService unguarded — from the background
 * (link drop while screen off) that throws
 * ForegroundServiceStartNotAllowedException on Android 12+ and
 * could crash the very reconnect path it was reporting. Starts
 * are now guarded and recorded in {@link #lastError()}, a manual
 * stop immediately blocks refresh-resurrection, and the
 * notification title says "reconnecting" while the link is down
 * instead of claiming "connected".
 */
public class BtForegroundService extends Service {
    private static final String CHANNEL_ID = "jl1_monkey_talkie";
    private static final int NOTIFICATION_ID = 950;
    static final String ACTION_DISCONNECT =
            "nl.dxjungle.jl1.action.DISCONNECT_MONKEY";
    private static final String EXTRA_STATUS = "status";

    private static volatile boolean running;
    private static volatile String statusText = "Monkey Talkie connected";
    private static volatile int unreadCount;
    private static volatile Runnable disconnectCallback;
    private static volatile String lastError = "";

    private PowerManager.WakeLock wakeLock;

    /** MainActivity registers how a notification Disconnect works. */
    public static void setDisconnectCallback(Runnable callback) {
        disconnectCallback = callback;
    }

    public static boolean isRunning() { return running; }

    /**
     * Last foreground-start failure ("" = none), for the UI to
     * surface instead of the link silently losing its service.
     */
    public static String lastError() { return lastError; }

    /**
     * Start (from the foreground) or refresh the notification.
     * Guarded: starting a foreground service from the background
     * throws on Android 12+, and a status refresh must never
     * crash the reconnect path it is reporting on.
     */
    public static void start(Context context, String status) {
        statusText = status;
        Intent intent = new Intent(context, BtForegroundService.class);
        intent.putExtra(EXTRA_STATUS, status);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            lastError = "";
        } catch (RuntimeException e) {
            lastError = "Foreground service could not start: "
                    + e.getMessage();
        }
    }

    /** Update status text; no-op when the service is not running. */
    public static void updateStatus(Context context, String status) {
        statusText = status;
        if (running) start(context, status);
    }

    /** Quiet unread-count refresh on the existing notification. */
    public static void updateUnread(Context context, int unread) {
        unreadCount = unread;
        if (running) start(context, statusText);
    }

    public static void stop(Context context) {
        // Block refresh-resurrection immediately: a late status
        // update racing this stop must not restart the service
        // after a manual disconnect.
        running = false;
        try {
            context.stopService(new Intent(context,
                    BtForegroundService.class));
        } catch (RuntimeException ignored) { }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags,
                                        int startId) {
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            Runnable callback = disconnectCallback;
            if (callback != null) callback.run();
            else stopSelf();
            return START_NOT_STICKY;
        }
        // statusText (static) is authoritative: an intent extra
        // can be older than a refresh that raced this start.
        createChannel();
        Notification notification = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo
                                .FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (RuntimeException e) {
            // e.g. connectedDevice prerequisites not met on
            // Android 14 (no BLUETOOTH_CONNECT grant): fail
            // visibly via lastError instead of crashing, and do
            // not claim to be running.
            running = false;
            lastError = "Foreground service refused: "
                    + e.getMessage();
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        lastError = "";
        acquireWakeLock();
        // Not sticky: if Android kills us anyway, a restarted shell
        // without the Activity's BLE session would lie about being
        // connected. The user reconnects from Settings.
        return START_NOT_STICKY;
    }

    /**
     * Android 15+ foreground-service timeout (no @Override: the
     * compile SDK is 34, the runtime still dispatches by
     * signature). Stop cleanly rather than being killed with a
     * stale "connected" notification.
     */
    public void onTimeout(int startId) {
        running = false;
        releaseWakeLock();
        stopSelf();
    }

    @Override public void onDestroy() {
        running = false;
        releaseWakeLock();
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        super.onDestroy();
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = (PowerManager)
                getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                "JL1Chat:MonkeyTalkie");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Monkey Talkie connection",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Keeps the Monkey Talkie Bluetooth "
                + "connection open while the screen is off. "
                + "No sound, no vibration.");
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(true);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23
                        ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 1, open, piFlags);
        Intent disconnect = new Intent(this, BtForegroundService.class);
        disconnect.setAction(ACTION_DISCONNECT);
        PendingIntent disconnectPi = PendingIntent.getService(
                this, 2, disconnect, piFlags);

        String text = statusText;
        if (unreadCount > 0) {
            text = text + " · " + unreadCount + " unread";
        }
        // Truthful title: while the link is down/reconnecting the
        // notification must not claim "connected".
        String low = text.toLowerCase(java.util.Locale.US);
        boolean reconnecting = low.contains("reconnect")
                || low.contains("connection lost")
                || low.contains("not connected")
                || low.contains("connecting");
        String title = reconnecting
                ? "JL1 Chat — Monkey Talkie reconnecting"
                : "JL1 Chat — Monkey Talkie connected";
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.aap_thumb)
                .setLargeIcon(BitmapFactory.decodeResource(
                        getResources(), R.drawable.aap_thumb))
                .setContentTitle(title)
                .setContentText(text)
                .setSubText("DX Jungle · dxjungle.nl")
                .setColor(0xFF80D94B) // Monkey Talkie green
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setNumber(unreadCount)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        "Disconnect", disconnectPi);
        if (Build.VERSION.SDK_INT < 26) {
            builder.setPriority(Notification.PRIORITY_LOW);
        }
        return builder.build();
    }
}
