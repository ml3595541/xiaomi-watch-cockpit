package com.dsh.cockpit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 开机 / 定时唤醒时尝试把数据桥服务拉起来 */
public class KeepAliveReceiver extends BroadcastReceiver {
    private static final String TAG = "CockpitBridge";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            Intent service = new Intent(context, BridgeService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(service);
            } else {
                context.startService(service);
            }
        } catch (Exception e) {
            Log.w(TAG, "keepalive start failed", e);
        }
    }
}
