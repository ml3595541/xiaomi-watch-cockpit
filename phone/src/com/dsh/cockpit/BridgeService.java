package com.dsh.cockpit;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GpsSatellite;
import android.location.GpsStatus;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import com.xiaomi.xms.wearable.Wearable;
import com.xiaomi.xms.wearable.auth.AuthApi;
import com.xiaomi.xms.wearable.auth.Permission;
import com.xiaomi.xms.wearable.message.MessageApi;
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener;
import com.xiaomi.xms.wearable.node.Node;
import com.xiaomi.xms.wearable.node.NodeApi;
import com.xiaomi.xms.wearable.tasks.OnFailureListener;
import com.xiaomi.xms.wearable.tasks.OnSuccessListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;

/**
 * 读取手机 GPS / 卫星 / 加速度，通过小米穿戴 interconnect 发给手表快应用。
 * 包名 com.dsh.cockpit 与手表端一致，签名也必须一致。
 */
public class BridgeService extends Service implements LocationListener, SensorEventListener {

    private static final String TAG = "CockpitBridge";

    /* 给 Activity 读的实时状态（同进程，简单静态字段） */
    public static volatile String STATUS = "";
    public static volatile boolean WATCH_CONNECTED = false;
    public static volatile String NODE_NAME = "";
    public static volatile long RTT_MS = -1;
    public static volatile long LAST_ACK_AT = 0;
    public static volatile long LAST_SEND_OK_AT = 0;
    public static volatile String LAST_ERROR = "";
    public static volatile int SAT_COUNT = 0;
    public static volatile int SAT_USED = 0;
    public static volatile List<SatInfo> SATS = new ArrayList<SatInfo>();
    public static volatile double SPEED_KMH = 0;
    public static volatile boolean RUNNING = false;
    public static volatile boolean MIFIT_INSTALLED = false;
    public static volatile boolean MIFIT_RUNNING = false;
    public static volatile boolean SERVICE_OK = false;

    public static class SatInfo {
        public final float az;
        public final float el;
        public final float snr;
        public final boolean used;
        public final int constellation;

        SatInfo(float az, float el, float snr, boolean used, int constellation) {
            this.az = az;
            this.el = el;
            this.snr = snr;
            this.used = used;
            this.constellation = constellation;
        }
    }

    private NodeApi nodeApi;
    private MessageApi messageApi;
    private AuthApi authApi;

    private String nodeId;
    private boolean ready = false;
    private int seq = 0;
    private long lastListenerAt = 0;

    private LocationManager locationManager;
    private SensorManager sensorManager;
    private PowerManager.WakeLock wakeLock;

    private Timer timer;
    private long lastSendAt = 0;

    private double speedMs = 0;
    private double lat = 0;
    private double lon = 0;
    private double alt = 0;
    private boolean hasLocation = false;

    private float ax = 0;
    private float ay = 0;
    private float az = 0;

    private Object gnssCallback;
    private GpsStatus.Listener gpsListener;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        RUNNING = true;
        checkMiFitness();
        startForegroundCompat();
        acquireWakeLock();

        try {
            nodeApi = Wearable.getNodeApi(getApplicationContext());
            messageApi = Wearable.getMessageApi(getApplicationContext());
            authApi = Wearable.getAuthApi(getApplicationContext());
        } catch (Exception e) {
            LAST_ERROR = "SDK 初始化失败：" + e.getMessage();
            STATUS = LAST_ERROR;
            Log.w(TAG, "sdk init failed", e);
        }

        startLocation();
        startSensor();

        timer = new Timer("cockpit-send", true);
        timer.schedule(new TimerTask() {
            @Override
            public void run() {
                tick();
            }
        }, 200, 200);

        connectNode();
        scheduleKeepAlive();
        STATUS = "已启动，等待手表连接…";
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 被从最近任务划掉后尽量拉起
        try {
            Intent restart = new Intent(getApplicationContext(), BridgeService.class);
            restart.setPackage(getPackageName());
            startService(restart);
        } catch (Exception ignored) {
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(this);
            } catch (Exception ignored) {
            }
            try {
                if (Build.VERSION.SDK_INT >= 24 && gnssCallback != null) {
                    locationManager.unregisterGnssStatusCallback((GnssStatus.Callback) gnssCallback);
                } else if (gpsListener != null) {
                    locationManager.removeGpsStatusListener(gpsListener);
                }
            } catch (Exception ignored) {
            }
        }
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        releaseWakeLock();
        RUNNING = false;
        SERVICE_OK = false;
        super.onDestroy();
    }

    /* ---------------- 小米穿戴 SDK ---------------- */

    private void connectNode() {
        if (nodeApi == null) {
            return;
        }
        try {
            nodeApi.getConnectedNodes()
                    .addOnSuccessListener(new OnSuccessListener<List<Node>>() {
                        @Override
                        public void onSuccess(List<Node> nodes) {
                            if (nodes != null && nodes.size() > 0) {
                                nodeId = nodes.get(0).id;
                                NODE_NAME = nodes.get(0).name;
                                WATCH_CONNECTED = true;
                                SERVICE_OK = true;
                                requestPermission();
                            } else {
                                WATCH_CONNECTED = false;
                                STATUS = "未发现已连接的手表";
                            }
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            WATCH_CONNECTED = false;
                            LAST_ERROR = "获取设备失败：" + e.getMessage();
                            STATUS = LAST_ERROR;
                        }
                    });
        } catch (Exception e) {
            LAST_ERROR = "获取设备异常：" + e.getMessage();
        }
    }

    private void requestPermission() {
        if (nodeId == null || authApi == null) {
            return;
        }
        authApi.requestPermission(nodeId, Permission.DEVICE_MANAGER)
                .addOnSuccessListener(new OnSuccessListener<Permission[]>() {
                    @Override
                    public void onSuccess(Permission[] permissions) {
                        ready = true;
                        SERVICE_OK = true;
                        STATUS = "已连接手表，正在同步数据";
                        setupMessageListener();
                    }
                })
                .addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(Exception e) {
                        ready = false;
                        LAST_ERROR = "手表授权失败：" + e.getMessage();
                        STATUS = LAST_ERROR;
                    }
                });
    }

    private void setupMessageListener() {
        if (messageApi == null || nodeId == null) {
            return;
        }
        try {
            messageApi.addListener(nodeId, new OnMessageReceivedListener() {
                @Override
                public void onMessageReceived(String node, byte[] message) {
                    try {
                        String text = new String(message, "UTF-8");
                        if (text.startsWith("\"")) {
                            text = new JSONArray("[" + text + "]").getString(0);
                        }
                        JSONObject o = new JSONObject(text);
                        if ("a".equals(o.optString("t"))) {
                            long ts = o.optLong("ts", 0);
                            if (ts > 0) {
                                RTT_MS = System.currentTimeMillis() - ts;
                                LAST_ACK_AT = System.currentTimeMillis();
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "addListener failed", e);
        }
    }

    private void tick() {
        if (nodeId == null) {
            connectNode();
            return;
        }
        if (!ready || messageApi == null) {
            return;
        }
        long now0 = System.currentTimeMillis();
        if (now0 - lastListenerAt > 30000) {
            lastListenerAt = now0;
            setupMessageListener();
        }
        long now = System.currentTimeMillis();
        if (now - lastSendAt < 180) {
            return;
        }
        lastSendAt = now;
        seq++;
        SPEED_KMH = speedMs * 3.6;

        String json = String.format(Locale.US,
                "{\"t\":\"p\",\"v\":%.2f,\"lat\":%.6f,\"lon\":%.6f,\"alt\":%.1f," +
                        "\"ax\":%.2f,\"ay\":%.2f,\"az\":%.2f,\"sat\":%d,\"satUsed\":%d," +
                        "\"rtt\":%d,\"ok\":%d,\"seq\":%d,\"ts\":%d}",
                SPEED_KMH, lat, lon, alt, ax, ay, az, SAT_COUNT, SAT_USED, RTT_MS, hasLocation ? 1 : 0, seq, now);

        try {
            messageApi.sendMessage(nodeId, json.getBytes("UTF-8"))
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            LAST_SEND_OK_AT = System.currentTimeMillis();
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            LAST_ERROR = "发送失败：" + e.getMessage();
                            STATUS = LAST_ERROR;
                        }
                    });
        } catch (Exception e) {
            LAST_ERROR = "发送异常：" + e.getMessage();
        }
    }

    /* ---------------- 定位与卫星 ---------------- */

    private void startLocation() {
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            return;
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0f, this);
        } catch (Exception e) {
            Log.w(TAG, "gps provider failed", e);
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000, 0f, this);
        } catch (Exception ignored) {
        }
        try {
            Location last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (last != null) {
                onLocationChanged(last);
            }
        } catch (Exception ignored) {
        }
        startGnss();
    }

    private void startGnss() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                GnssStatus.Callback callback = new GnssStatus.Callback() {
                    @Override
                    public void onSatelliteStatusChanged(GnssStatus status) {
                        updateGnss(status);
                    }
                };
                gnssCallback = callback;
                locationManager.registerGnssStatusCallback(callback, null);
            } else {
                gpsListener = new GpsStatus.Listener() {
                    @Override
                    public void onGpsStatusChanged(int event) {
                        if (event == GpsStatus.GPS_EVENT_SATELLITE_STATUS) {
                            try {
                                GpsStatus st = locationManager.getGpsStatus(null);
                                updateGpsStatus(st);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                };
                locationManager.addGpsStatusListener(gpsListener);
            }
        } catch (Exception e) {
            Log.w(TAG, "start gnss failed", e);
        }
    }

    private void updateGnss(GnssStatus status) {
        List<SatInfo> list = new ArrayList<SatInfo>();
        int used = 0;
        int n = status.getSatelliteCount();
        for (int i = 0; i < n; i++) {
            boolean u = status.usedInFix(i);
            if (u) {
                used++;
            }
            list.add(new SatInfo(status.getAzimuthDegrees(i), status.getElevationDegrees(i),
                    status.getCn0DbHz(i), u, status.getConstellationType(i)));
        }
        SATS = list;
        SAT_COUNT = n;
        SAT_USED = used;
    }

    @SuppressWarnings("deprecation")
    private void updateGpsStatus(GpsStatus st) {
        List<SatInfo> list = new ArrayList<SatInfo>();
        int used = 0;
        int n = 0;
        if (st != null) {
            for (GpsSatellite sat : st.getSatellites()) {
                n++;
                if (sat.usedInFix()) {
                    used++;
                }
                list.add(new SatInfo(sat.getAzimuth(), sat.getElevation(),
                        sat.getSnr(), sat.usedInFix(), 1));
            }
        }
        SATS = list;
        SAT_COUNT = n;
        SAT_USED = used;
    }

    @Override
    public void onLocationChanged(Location location) {
        if (location == null) {
            return;
        }
        hasLocation = true;
        speedMs = location.hasSpeed() ? location.getSpeed() : 0;
        lat = location.getLatitude();
        lon = location.getLongitude();
        alt = location.hasAltitude() ? location.getAltitude() : 0;
    }

    @Override
    public void onProviderDisabled(String provider) {
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    /* ---------------- 加速度计 ---------------- */

    private void startSensor() {
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null) {
            return;
        }
        Sensor acc = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc != null) {
            sensorManager.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER && event.values.length >= 3) {
            ax = event.values[0];
            ay = event.values[1];
            az = event.values[2];
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private void checkMiFitness() {
        try {
            PackageManager pm = getPackageManager();
            boolean installed = false;
            try {
                pm.getPackageInfo("com.mi.health", 0);
                installed = true;
            } catch (Exception ignored) {
                try {
                    pm.getPackageInfo("com.xiaomi.wearable", 0);
                    installed = true;
                } catch (Exception ignored2) {
                }
            }
            MIFIT_INSTALLED = installed;

            boolean running = false;
            try {
                ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    java.util.List<ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
                    if (list != null) {
                        for (ActivityManager.RunningAppProcessInfo info : list) {
                            if (info.processName != null && (info.processName.startsWith("com.mi.health")
                                    || info.processName.startsWith("com.xiaomi.wearable"))) {
                                running = true;
                                break;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            MIFIT_RUNNING = running;
        } catch (Exception ignored) {
        }
    }

    private void scheduleKeepAlive() {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            Intent intent = new Intent(this, KeepAliveReceiver.class);
            intent.setAction("com.dsh.cockpit.KEEPALIVE");
            int flags = Build.VERSION.SDK_INT >= 23
                    ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                    : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getBroadcast(this, 1, intent, flags);
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 60000, 15 * 60000, pi);
        } catch (Exception ignored) {
        }
    }

    /* ---------------- 前台服务 / 电源 ---------------- */

    private void startForegroundCompat() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    "cockpit", "手表HUD数据桥接", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(channel);
        }

        Intent intent = new Intent(this, MainActivity.class);
        int flags = Build.VERSION.SDK_INT >= 23
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "cockpit")
                : new Notification.Builder(this);

        Notification notification = builder
                .setContentTitle("手表HUD")
                .setContentText("正在向手表同步 GPS 与卫星数据")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(1, notification);
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cockpit:bridge");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
    }
}
