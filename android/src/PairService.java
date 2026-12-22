package org.dotabyss.player;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

/** A short-lived foreground session while Settings owns the screen. */
public final class PairService extends Service {
    static final String CHANNEL = "pairing";
    static final String PREFS = "wireless";
    static final String READY = "ready";
    static final String STATE = "state";
    static final String START = "start";
    private static final String REPLY = "reply";
    private static final int ID = 31;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LocalDiscovery discovery;
    private int port;
    private boolean finished, pairing;

    static void channel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "本机配对",
            NotificationManager.IMPORTANCE_HIGH);
        channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private Notification notification(String title, String body, boolean reply) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
            new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP |
                Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentTitle(title).setContentText(body).setContentIntent(open)
            .setAutoCancel(finished).setOngoing(!finished).setOnlyAlertOnce(!reply);
        if (reply) {
            int flags = PendingIntent.FLAG_CANCEL_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent action = PendingIntent.getService(this, 1,
                new Intent(this, PairService.class).setAction(REPLY), flags);
            RemoteInput input = new RemoteInput.Builder("code").setLabel("六位配对码").build();
            builder.addAction(new Notification.Action.Builder(null, "输入配对码", action)
                .addRemoteInput(input).setAllowGeneratedReplies(false).build());
        }
        return builder.build();
    }

    private void show(String title, String body, boolean reply) {
        getSystemService(NotificationManager.class).notify(ID, notification(title, body, reply));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && START.equals(intent.getAction()) && !pairing) {
            if (discovery != null) discovery.close();
            main.removeCallbacksAndMessages(null);
            port = 0;
            startForeground(ID, notification("等待系统显示配对码",
                "无线调试 → 使用配对码配对设备", false));
            main.postDelayed(() -> finish("配对超时，请重新开始", false), 150000);
            discovery = new LocalDiscovery(this, LocalDiscovery.PAIR, 120, n -> {
                if (n == 0) { finish("未发现本机配对，请检查 Wi-Fi 和无线调试", false); return; }
                port = n;
                android.util.Log.i("AbyssImport", "Local pairing service found");
                show("输入系统显示的六位配对码", "保持系统弹窗开启，点下方输入配对码", true);
            });
        } else if (discovery == null) {
            stopSelf();
        } else if (!finished && !pairing && port != 0 && intent != null && REPLY.equals(intent.getAction())) {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            String code = results == null ? "" : results.getCharSequence("code", "").toString().trim();
            if (!code.matches("[0-9]{6}")) {
                show("请输入六位数字", "查看系统配对弹窗后重新输入", true);
            } else {
                pairing = true;
                show("正在与本机配对…", "请保持系统弹窗开启", false);
                worker.execute(() -> pair(code));
            }
        }
        return START_NOT_STICKY;
    }

    private void pair(String code) {
        try (Wireless adb = new Wireless()) {
            if (adb.pair("127.0.0.1", port, code)) {
                main.post(() -> finish("配对成功，点击返回并自动扫描", true));
                return;
            }
        } catch (Exception | LinkageError e) {
            android.util.Log.w("AbyssImport", "Pairing: " + e.getClass().getSimpleName());
        }
        main.post(() -> finish("配对失败，请重新打开配对码弹窗", false));
    }

    private void finish(String state, boolean success) {
        if (finished) return;
        finished = true;
        main.removeCallbacksAndMessages(null);
        if (discovery != null) discovery.close();
        getSharedPreferences(PREFS, 0).edit().putBoolean(READY, success).putString(STATE, state).apply();
        stopForeground(STOP_FOREGROUND_DETACH);
        show(state, "点此返回深渊放映室", false);
        stopSelf();
    }

    @Override public void onDestroy() {
        finished = true;
        main.removeCallbacksAndMessages(null);
        if (discovery != null) discovery.close();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
