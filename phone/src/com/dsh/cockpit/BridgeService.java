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
import android.content.SharedPreferences;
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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.GZIPInputStream;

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
    public static volatile long LAST_SEND_OK_AT = 0;
    public static volatile String DIAG_TEXT = "等待手表上报";
    public static volatile long DIAG_AT = 0;
    private boolean diagListenerAdded = false;
    public static volatile String WEATHER_LABEL = "Open-Meteo";
    public static volatile String WEATHER_SRC = "open";
    public static volatile long WEATHER_AT = 0;
    public static volatile boolean FORCE_WEATHER = false;
    private long lastWeatherAt = 0;
    private String weatherSrc = "open";
    private SharedPreferences prefs;
    public static volatile int SEND_OK = 0;
    public static volatile int SEND_FAIL = 0;
    private volatile boolean sendBusy = false;
    private volatile long sendBusyAt = 0;
    private volatile long sendInterval = 250;
    private int okStreak = 0;
    private long lastFailUiAt = 0;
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
        prefs = getSharedPreferences("cockpit", MODE_PRIVATE);
        weatherSrc = prefs.getString("weather_src", "open");
        WEATHER_SRC = weatherSrc;
        WEATHER_LABEL = "qweather".equals(weatherSrc) ? "和风天气" : "Open-Meteo";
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
        if (diagListenerAdded || messageApi == null || nodeId == null) {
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
                        if ("diag".equals(o.optString("t"))) {
                            int run = o.optInt("run", 0);
                            String err = o.optString("err", "");
                            DIAG_TEXT = "上次运行 " + run + " 秒" + (err.length() > 0 ? " · 错误: " + err : " · 无错误");
                            DIAG_AT = System.currentTimeMillis();
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
            diagListenerAdded = true;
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
        if (FORCE_WEATHER) {
            FORCE_WEATHER = false;
            lastWeatherAt = 0;
        }
        if (hasLocation && now - lastWeatherAt > 1800000) {
            lastWeatherAt = now;
            fetchWeatherAsync();
        }
        if (sendBusy) {
            if (now - sendBusyAt < 1000) {
                return;
            }
            sendBusy = false;
        }
        if (now - lastSendAt < 180) {
            return;
        }
        lastSendAt = now;
        sendBusy = true;
        sendBusyAt = now;
        seq++;
        SPEED_KMH = speedMs * 3.6;

        String json = String.format(Locale.US,
                "{\"t\":\"p\",\"v\":%.2f,\"lat\":%.6f,\"lon\":%.6f,\"alt\":%.1f," +
                        "\"ax\":%.2f,\"ay\":%.2f,\"az\":%.2f,\"sat\":%d,\"satUsed\":%d," +
                        "\"ok\":%d,\"seq\":%d,\"ts\":%d}",
                SPEED_KMH, lat, lon, alt, ax, ay, az, SAT_COUNT, SAT_USED, hasLocation ? 1 : 0, seq, now);

        try {
            messageApi.sendMessage(nodeId, json.getBytes("UTF-8"))
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            LAST_SEND_OK_AT = System.currentTimeMillis();
                            SEND_OK++;
                            sendBusy = false;
                            okStreak++;
                            if (okStreak > 20 && sendInterval > 250) {
                                sendInterval -= 25;
                                okStreak = 0;
                            }
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            SEND_FAIL++;
                            sendBusy = false;
                            okStreak = 0;
                            if (sendInterval < 600) {
                                sendInterval += 50;
                            }
                            long nowF = System.currentTimeMillis();
                            if (nowF - lastFailUiAt > 5000) {
                                lastFailUiAt = nowF;
                                LAST_ERROR = "发送失败：" + e.getMessage();
                                STATUS = LAST_ERROR;
                            }
                        }
                    });
        } catch (Exception e) {
            sendBusy = false;
            LAST_ERROR = "发送异常：" + e.getMessage();
        }
    }

    public static void setWeatherSource(Context ctx, String src) {
        ctx.getSharedPreferences("cockpit", Context.MODE_PRIVATE).edit().putString("weather_src", src).apply();
        WEATHER_SRC = src;
        WEATHER_LABEL = "qweather".equals(src) ? "和风天气" : "Open-Meteo";
        FORCE_WEATHER = true;
    }

    /* ---------------- 天气 ---------------- */

    private void fetchWeatherAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String json = "qweather".equals(weatherSrc) ? fetchQWeatherJson() : fetchOpenMeteoJson();
                    if (json != null) {
                        sendWeather(json);
                    }
                } catch (Exception e) {
                    LAST_ERROR = "天气获取失败：" + e.getMessage();
                }
            }
        }).start();
    }

    private void sendWeather(String json) {
        try {
            if (messageApi != null && nodeId != null) {
                messageApi.sendMessage(nodeId, json.getBytes("UTF-8"));
            }
            WEATHER_AT = System.currentTimeMillis();
        } catch (Exception e) {
            LAST_ERROR = "天气发送失败：" + e.getMessage();
        }
    }

    private String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("Accept-Encoding", "gzip");
        InputStream in = c.getInputStream();
        if ("gzip".equalsIgnoreCase(c.getContentEncoding())) {
            in = new GZIPInputStream(in);
        }
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) {
            sb.append(line);
        }
        r.close();
        return sb.toString();
    }

    private String wmoName(int code) {
        if (code == 0) return "晴";
        if (code <= 3) return "多云";
        if (code == 45 || code == 48) return "雾";
        if (code >= 51 && code <= 57) return "小雨";
        if (code >= 61 && code <= 67) return "雨";
        if (code >= 71 && code <= 77) return "雪";
        if (code >= 80 && code <= 82) return "阵雨";
        if (code >= 95) return "雷阵雨";
        return "多云";
    }

    private String fetchOpenMeteoJson() throws Exception {
        String base = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code" +
                "&hourly=temperature_2m,weather_code,precipitation_probability" +
                "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1";
        JSONObject d = new JSONObject(httpGet(base));
        JSONObject cur = d.getJSONObject("current");
        JSONObject hourly = d.getJSONObject("hourly");
        JSONArray ht = hourly.getJSONArray("time");
        JSONArray hv = hourly.getJSONArray("temperature_2m");
        JSONArray hc = hourly.getJSONArray("weather_code");
        JSONArray hp = hourly.getJSONArray("precipitation_probability");
        String hourPrefix = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US).format(new java.util.Date());
        int start = 0;
        for (int i = 0; i < ht.length(); i++) {
            if (ht.getString(i).startsWith(hourPrefix)) {
                start = i;
                break;
            }
        }
        JSONArray hours = new JSONArray();
        for (int i = start; i < start + 4 && i < ht.length(); i++) {
            JSONObject h = new JSONObject();
            h.put("t", ht.getString(i).substring(11, 16));
            h.put("v", (int) Math.round(hv.getDouble(i)));
            h.put("w", wmoName(hc.getInt(i)));
            hours.put(h);
        }
        int maxProb = 0;
        for (int i = start; i < start + 2 && i < hp.length(); i++) {
            maxProb = Math.max(maxProb, hp.isNull(i) ? 0 : hp.getInt(i));
        }
        String rain = maxProb >= 60 ? "未来两小时可能有雨" : (maxProb >= 30 ? "未来两小时可能有零星降水" : "未来两小时无降水");
        String air = "AQI --";
        int aqiVal = -1;
        try {
            String ab = httpGet("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + lat +
                    "&longitude=" + lon + "&current=european_aqi");
            JSONObject a = new JSONObject(ab).getJSONObject("current");
            int aqi = (int) Math.round(a.getDouble("european_aqi"));
            aqiVal = aqi;
            air = aqiCategory(aqi) + " · AQI " + aqi;
        } catch (Exception ignored) {
        }
        JSONObject daily = d.getJSONObject("daily");
        JSONObject o = new JSONObject();
        o.put("t", "w");
        o.put("temp", (int) Math.round(cur.getDouble("temperature_2m")));
        o.put("feels", (int) Math.round(cur.getDouble("apparent_temperature")));
        o.put("hum", (int) Math.round(cur.getDouble("relative_humidity_2m")));
        o.put("text", wmoName(cur.getInt("weather_code")));
        o.put("min", (int) Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)));
        o.put("max", (int) Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)));
        o.put("hours", hours);
        o.put("air", air);
        o.put("aqi", aqiVal);
        o.put("rain", rain);
        o.put("city", "");
        o.put("src", "Open-Meteo");
        o.put("ts", System.currentTimeMillis());
        return o.toString();
    }

    private String aqiCategory(int aqi) {
        if (aqi <= 20) return "优";
        if (aqi <= 40) return "良";
        if (aqi <= 60) return "中等";
        if (aqi <= 80) return "差";
        if (aqi <= 100) return "很差";
        return "极差";
    }

    private String fetchQWeatherJson() throws Exception {
        String host = "https://q22yw3thxx.re.qweatherapi.com";
        String key = "key=2a21d2c60f2e469a933c4b35cd8afee5";
        String loc = String.format(Locale.US, "%.2f,%.2f", lon, lat);
        JSONObject now = new JSONObject(httpGet(host + "/v7/weather/now?location=" + loc + "&" + key));
        JSONObject h24 = new JSONObject(httpGet(host + "/v7/weather/24h?location=" + loc + "&" + key));
        JSONObject d7 = new JSONObject(httpGet(host + "/v7/weather/7d?location=" + loc + "&" + key));
        JSONObject geo = new JSONObject(httpGet(host + "/geo/v2/city/lookup?location=" + loc + "&" + key + "&range=cn"));
        JSONObject air = new JSONObject(httpGet(host + "/airquality/v1/current/" + lat + "/" + lon + "?" + key));
        JSONObject min = new JSONObject(httpGet(host + "/v7/minutely/5m?location=" + loc + "&" + key));

        JSONObject n = now.getJSONObject("now");
        JSONArray hourly = h24.getJSONArray("hourly");
        JSONArray hours = new JSONArray();
        for (int i = 0; i < 4 && i < hourly.length(); i++) {
            JSONObject h = hourly.getJSONObject(i);
            JSONObject x = new JSONObject();
            x.put("t", h.getString("fxTime").substring(11, 16));
            x.put("v", (int) Math.round(h.getDouble("temp")));
            x.put("w", h.getString("text"));
            hours.put(x);
        }
        JSONObject day = d7.getJSONArray("daily").getJSONObject(0);
        String city = "";
        JSONArray locs = geo.optJSONArray("location");
        if (locs != null && locs.length() > 0) {
            city = locs.getJSONObject(0).optString("name", "");
        }
        String airText = "AQI --";
        int aqiVal = -1;
        JSONArray idx = air.optJSONArray("indexes");
        if (idx != null && idx.length() > 0) {
            JSONObject a = idx.getJSONObject(0);
            String aqiStr = a.optString("aqiDisplay", a.optString("aqi", "-1"));
            try { aqiVal = (int) Math.round(Double.parseDouble(aqiStr)); } catch (Exception ignored) {}
            airText = a.optString("category", "--") + " · AQI " + aqiStr;
        }
        String rain = min.optString("summary", "");

        JSONObject o = new JSONObject();
        o.put("t", "w");
        o.put("temp", (int) Math.round(n.getDouble("temp")));
        o.put("feels", (int) Math.round(n.getDouble("feelsLike")));
        o.put("hum", (int) Math.round(n.getDouble("humidity")));
        o.put("text", n.optString("text", ""));
        o.put("min", (int) Math.round(day.getDouble("tempMin")));
        o.put("max", (int) Math.round(day.getDouble("tempMax")));
        o.put("hours", hours);
        o.put("air", airText);
        o.put("aqi", aqiVal);
        o.put("rain", rain);
        o.put("city", city);
        o.put("src", "和风天气");
        o.put("ts", System.currentTimeMillis());
        return o.toString();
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
