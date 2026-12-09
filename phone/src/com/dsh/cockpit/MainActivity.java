package com.dsh.cockpit;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.text.InputType;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQ_LOCATION = 1001;
    private static final int REQ_PERM_BASE = 2000;

    private LinearLayout statusPage;
    private LinearLayout explainPage;
    private LinearLayout permPage;
    private TextView tvStatus, tvWatch, tvSend, tvSat, tvSpeed, tvWeather, tvDiag;
    private long lastWeatherTap = 0;
    private TextView tabStatus, tabPerm, tabExplain;
    private SkyView skyView;
    private Button btnToggle;
    private TextView tvMi;
    private LinearLayout permList;

    private final Handler handler = new Handler();
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        ensureLocation();
        refreshPermissions();
        switchPage(0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    /* ---------------- UI ---------------- */

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(16), dp(12), dp(16), dp(8));

        tabStatus = new TextView(this);
        tabStatus.setText("状态");
        tabStatus.setTextSize(18);
        tabStatus.setGravity(Gravity.CENTER);
        tabStatus.setTextColor(Color.WHITE);
        tabStatus.setPadding(0, dp(10), 0, dp(10));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tabStatus.setLayoutParams(lp1);
        tabStatus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchPage(0);
            }
        });

        tabPerm = new TextView(this);
        tabPerm.setText("权限");
        tabPerm.setTextSize(18);
        tabPerm.setGravity(Gravity.CENTER);
        tabPerm.setTextColor(0xFF808690);
        tabPerm.setPadding(0, dp(10), 0, dp(10));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tabPerm.setLayoutParams(lp2);
        tabPerm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchPage(1);
            }
        });

        tabExplain = new TextView(this);
        tabExplain.setText("说明");
        tabExplain.setTextSize(18);
        tabExplain.setGravity(Gravity.CENTER);
        tabExplain.setTextColor(0xFF808690);
        tabExplain.setPadding(0, dp(10), 0, dp(10));
        tabExplain.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        tabExplain.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchPage(2);
            }
        });

        tabs.addView(tabStatus);
        tabs.addView(tabPerm);
        tabs.addView(tabExplain);
        root.addView(tabs);

        FrameLayout content = new FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        content.setLayoutParams(clp);

        statusPage = buildStatusPage();
        permPage = buildPermPage();
        explainPage = buildExplainPage();
        content.addView(statusPage);
        content.addView(permPage);
        content.addView(explainPage);
        root.addView(content);
        return root;
    }

    private LinearLayout buildStatusPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(8), dp(20), dp(12));

        tvStatus = new TextView(this);
        tvStatus.setTextColor(0xFFB0B6BE);
        tvStatus.setTextSize(14);
        page.addView(tvStatus);

        tvWatch = new TextView(this);
        tvWatch.setTextColor(Color.WHITE);
        tvWatch.setTextSize(18);
        tvWatch.setPadding(0, dp(10), 0, 0);
        page.addView(tvWatch);


        tvSend = new TextView(this);
        tvSend.setTextColor(0xFF9AA0A8);
        tvSend.setTextSize(15);
        tvSend.setPadding(0, dp(4), 0, 0);
        page.addView(tvSend);

        tvSat = new TextView(this);
        tvSat.setTextColor(0xFF9AA0A8);
        tvSat.setTextSize(15);
        tvSat.setPadding(0, dp(4), 0, 0);
        page.addView(tvSat);

        tvDiag = new TextView(this);
        tvDiag.setTextColor(0xFF9AA0A8);
        tvDiag.setTextSize(14);
        tvDiag.setPadding(0, dp(6), 0, 0);
        page.addView(tvDiag);

        tvWeather = new TextView(this);
        tvWeather.setTextColor(0xFF9AA0A8);
        tvWeather.setTextSize(15);
        tvWeather.setPadding(0, dp(4), 0, 0);
        tvWeather.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - lastWeatherTap < 350) {
                    lastWeatherTap = 0;
                    showWeatherPassword();
                } else {
                    lastWeatherTap = now;
                }
            }
        });
        page.addView(tvWeather);

        tvSpeed = new TextView(this);
        tvSpeed.setTextColor(0xFF9AA0A8);
        tvSpeed.setTextSize(15);
        tvSpeed.setPadding(0, dp(4), 0, 0);
        page.addView(tvSpeed);

        tvMi = new TextView(this);
        tvMi.setTextColor(0xFF9AA0A8);
        tvMi.setTextSize(15);
        tvMi.setPadding(0, dp(4), 0, 0);
        page.addView(tvMi);

        Button openMi = new Button(this);
        openMi.setText("打开小米运动健康");
        openMi.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMiFitness();
            }
        });
        page.addView(openMi);

        skyView = new SkyView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        skyView.setLayoutParams(slp);
        page.addView(skyView);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(8), 0, 0);

        btnToggle = new Button(this);
        btnToggle.setText("启动");
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (BridgeService.RUNNING) {
                    stopService(new Intent(MainActivity.this, BridgeService.class));
                    BridgeService.STATUS = "已停止";
                } else {
                    startBridge();
                }
            }
        });
        buttons.addView(btnToggle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Button battery = new Button(this);
        battery.setText("电池白名单");
        battery.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestBatteryWhitelist();
            }
        });
        buttons.addView(battery, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        page.addView(buttons);
        return page;
    }

    private TextView para(String text, int color, boolean bold, float size) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(size);
        if (bold) {
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        }
        tv.setPadding(0, dp(8), 0, 0);
        tv.setLineSpacing(dp(4), 1f);
        return tv;
    }

    private LinearLayout buildExplainPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(8), dp(20), dp(12));

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, 0, 0, dp(24));

        box.addView(para("使用说明", Color.WHITE, true, 22));
        box.addView(para("1. 权限", 0xFF22D3EE, true, 18));
        box.addView(para("必须给手机端足够的权限：定位（始终允许）、后台定位、通知、前台服务、唤醒锁、电池优化白名单。权限页里逐项点开授予即可。", 0xFFB0B6BE, false, 15));

        box.addView(para("2. 操作步骤", 0xFF22D3EE, true, 18));
        box.addView(para("手机端和手表端同时打开，并确保小米运动健康正常运行。", 0xFFB0B6BE, false, 15));
        box.addView(para("如果运行不正常，在打开手机端和手表端后，点击跳转小米运动健康点击同步，同步无异常即可使用。", 0xFFFF3B30, true, 15));
        box.addView(para("手表端可获取定位，也可配合手机端 App 使用获取 GPS 定位。", 0xFFB0B6BE, false, 15));
        box.addView(para("手机端可安装在车机上，获取车机端的 GPS 定位数据；如安装在车机端，请一定安装小米运动健康并用它连接手表，不然无法获取数据。", 0xFFFF3B30, true, 15));

        box.addView(para("3. 手表端下载", 0xFF22D3EE, true, 18));
        final String url = "https://pan.quark.cn/s/cdf114eed4e4?pwd=iLJk";
        TextView link = para(url, 0xFF4FA3FF, false, 14);
        link.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, url, Toast.LENGTH_LONG).show();
                }
            }
        });
        box.addView(link);

        box.addView(para("作者：SnownyCC", 0xFF22D3EE, true, 16));

        scroll.addView(box);
        page.addView(scroll);
        return page;
    }

    private LinearLayout buildPermPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(8), dp(20), dp(12));

        TextView hint = new TextView(this);
        hint.setText("点击未授权的权限项可发起申请（Android 6+ 弹窗）");
        hint.setTextColor(0xFF808690);
        hint.setTextSize(13);
        page.addView(hint);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        scroll.setLayoutParams(slp);

        permList = new LinearLayout(this);
        permList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(permList);
        page.addView(scroll);

        Button refresh = new Button(this);
        refresh.setText("刷新授权状态");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshPermissions();
            }
        });
        page.addView(refresh);
        return page;
    }

    private void switchPage(int index) {
        statusPage.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        permPage.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        explainPage.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        tabStatus.setTextColor(index == 0 ? Color.WHITE : 0xFF808690);
        tabPerm.setTextColor(index == 1 ? Color.WHITE : 0xFF808690);
        tabExplain.setTextColor(index == 2 ? Color.WHITE : 0xFF808690);
        if (index == 1) {
            refreshPermissions();
        }
    }

    /* ---------------- 状态刷新 ---------------- */

    private void refreshStatus() {
        tvStatus.setText(TextUtils.isEmpty(BridgeService.STATUS)
                ? "未启动" : BridgeService.STATUS);

        tvWatch.setText("手表连接：" + (BridgeService.WATCH_CONNECTED
                ? "已连接 " + (BridgeService.NODE_NAME == null ? "" : BridgeService.NODE_NAME)
                : "未连接"));

        long now = System.currentTimeMillis();

        if (BridgeService.LAST_SEND_OK_AT > 0) {
            tvSend.setText("最近发送：" + Math.max(0, now - BridgeService.LAST_SEND_OK_AT) + " ms 前 · 成功 " + BridgeService.SEND_OK + " / 失败 " + BridgeService.SEND_FAIL);
        } else {
            tvSend.setText("最近发送：--");
        }

        if (btnToggle != null) {
            btnToggle.setText(BridgeService.RUNNING ? "停止" : "启动");
        }

        String mi;
        if (!BridgeService.MIFIT_INSTALLED) {
            mi = "小米运动健康：未安装";
        } else if (BridgeService.SERVICE_OK || BridgeService.MIFIT_RUNNING) {
            mi = "小米运动健康：已安装 · 运行正常";
        } else {
            mi = "小米运动健康：已安装 · 未检测到运行（后台可能被限制）";
        }
        tvMi.setText(mi);

        tvSat.setText("卫星：" + BridgeService.SAT_COUNT + " 颗，参与定位 " + BridgeService.SAT_USED + " 颗");
        tvDiag.setText("手表诊断：" + BridgeService.DIAG_TEXT);

        if (BridgeService.WEATHER_AT > 0) {
            String wt = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date(BridgeService.WEATHER_AT));
            tvWeather.setText("天气获取：" + BridgeService.WEATHER_LABEL + " · " + wt + " 更新（双击设置）");
        } else {
            tvWeather.setText("天气获取：" + BridgeService.WEATHER_LABEL + " · 等待获取（双击设置）");
        }
        tvSpeed.setText(String.format(java.util.Locale.US, "手机速度：%.1f km/h", BridgeService.SPEED_KMH));

        skyView.setSats(BridgeService.SATS);
    }

    /* ---------------- 权限 ---------------- */

    private boolean granted(String perm) {
        if (Build.VERSION.SDK_INT < 23) {
            return true;
        }
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void addPermRow(String name, String perm, final boolean special) {
        boolean ok;
        if (special) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            ok = Build.VERSION.SDK_INT >= 23 && pm != null
                    && pm.isIgnoringBatteryOptimizations(getPackageName());
        } else {
            ok = granted(perm);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(14), 0, dp(14));

        TextView tv = new TextView(this);
        tv.setText(name);
        tv.setTextSize(16);
        tv.setTextColor(Color.WHITE);
        row.addView(tv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView st = new TextView(this);
        st.setText(ok ? "已授权" : "未授权");
        st.setTextSize(14);
        st.setTextColor(ok ? 0xFF00E676 : 0xFFFF5252);
        row.addView(st);

        final String p = perm;
        final boolean sp = special;
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sp) {
                    requestBatteryWhitelist();
                } else if (Build.VERSION.SDK_INT >= 23) {
                    requestPermissions(new String[]{p}, REQ_PERM_BASE);
                }
            }
        });
        permList.addView(row);
    }

    private void refreshPermissions() {
        if (permList == null) {
            return;
        }
        permList.removeAllViews();

        addPermRow("定位（精确）", Manifest.permission.ACCESS_FINE_LOCATION, false);
        addPermRow("定位（粗略）", Manifest.permission.ACCESS_COARSE_LOCATION, false);
        if (Build.VERSION.SDK_INT >= 29) {
            addPermRow("后台定位", Manifest.permission.ACCESS_BACKGROUND_LOCATION, false);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                addPermRow("通知", "android.permission.POST_NOTIFICATIONS", false);
            } catch (Throwable ignored) {
            }
        }
        addPermRow("前台服务", "android.permission.FOREGROUND_SERVICE", false);
        addPermRow("唤醒锁", Manifest.permission.WAKE_LOCK, false);
        addPermRow("电池优化白名单", "", true);
    }

    /* ---------------- 动作 ---------------- */

    private void openMiFitness() {
        Intent intent = getPackageManager().getLaunchIntentForPackage("com.mi.health");
        if (intent == null) {
            intent = getPackageManager().getLaunchIntentForPackage("com.xiaomi.wearable");
        }
        if (intent != null) {
            startActivity(intent);
        } else {
            Toast.makeText(this, "未安装小米运动健康", Toast.LENGTH_LONG).show();
        }
    }

    private void ensureLocation() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
            return;
        }
        startBridge();
    }

    private void startBridge() {
        Intent intent = new Intent(this, BridgeService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private void requestBatteryWhitelist() {
        if (Build.VERSION.SDK_INT < 23) {
            Toast.makeText(this, "Android 6.0 以下无需设置", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Toast.makeText(this, "已在白名单中", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_LOCATION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startBridge();
            } else {
                Toast.makeText(this, "定位权限被拒绝", Toast.LENGTH_LONG).show();
            }
        }
        refreshPermissions();
    }

    private void showWeatherPassword() {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        new AlertDialog.Builder(this)
                .setTitle("天气设置密码")
                .setView(et)
                .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        if ("285474".equals(et.getText().toString().trim())) {
                            showWeatherSource();
                        } else {
                            Toast.makeText(MainActivity.this, "密码错误", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showWeatherSource() {
        final String[] items = {"Open-Meteo", "和风天气"};
        int checked = "qweather".equals(BridgeService.WEATHER_SRC) ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("天气数据源")
                .setSingleChoiceItems(items, checked, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        BridgeService.setWeatherSource(MainActivity.this, which == 1 ? "qweather" : "open");
                        d.dismiss();
                        refreshStatus();
                    }
                })
                .show();
    }
}
