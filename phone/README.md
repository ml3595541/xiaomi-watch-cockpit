# 手表HUD数据桥接（Android）v1.5

把手手机的 **GPS 速度/位置** 和 **加速度计** 通过小米穿戴 `interconnect` 通道发送给手表快应用，
解决手表 GPS 被系统限制（部分固件只对 C++ 原生应用开放定位）的问题。

- 包名：`com.dsh.cockpit`（必须与手表快应用一致）
- 签名：`../car-dash/sign/` 的证书（必须与手表 rpk 一致）
- minSdk：19（Android 4.4），targetSdk：30
- 依赖：`libs/xms-wearable.jar`（从小米官方 `xms-wearable-lib_1.4_release.aar` 提取）

## 功能

- **小米运动健康状态**：显示未安装 / 已安装 · 运行正常 / 未检测到运行，并提供一键跳转按钮
- **说明页**：权限要求、操作步骤、异常处理（红字加粗）、手表端下载地址、作者 SnownyCC

- **状态页**：手表连接状态、消息最近发送时间、**往返延迟（RTT）**、卫星数/参与定位数、手机速度、**卫星天空图**（方位/高度角，实心=参与定位）
- **权限页**：列出定位（精确/粗略/后台）、通知、前台服务、唤醒锁、电池优化白名单，显示授权状态，点击未授权项直接弹系统申请
- **自动运行**：打开 App 自动启动服务，单个按钮在「启动/停止」间切换
- **图标**：与手表端相同的仪表图标
- **保活**：前台服务常驻通知 + WakeLock + `START_STICKY` + 被划掉后自动重启 + AlarmManager 每 15 分钟守护 + 开机自启 + 电池优化白名单入口
- 每 200 ms 向手表发送一次：速度、经纬度、海拔、加速度、序号、时间戳；手表回执后计算 RTT

## 工作方式

```
GPS / 加速度计 → BridgeService（前台服务）→ 小米穿戴 SDK → 手表快应用
```

启动后每秒发送一条 UTF-8 JSON：

```json
{"t":"p","v":45.2,"lat":30.123456,"lon":120.123456,"alt":12.0,
 "ax":0.1,"ay":9.7,"az":0.3,"ok":1,"ts":1765000000000}
```

- `v`：车速 km/h（来自 `Location.getSpeed() * 3.6`）
- `sat` / `satUsed`：卫星总数 / 参与定位数（手表端直接显示）
- `seq` / `ts`：序号与发送时间戳，手表回执 `{"t":"a","seq":n,"ts":...}` 用于算往返延迟
- `lat/lon/alt`：GPS 位置与海拔
- `ax/ay/az`：加速度计三轴（m/s²，含重力）
- `ok`：1 表示已有定位

手表端（rpk 1.6.0）收到后用车速刷新表盘、用经纬度取天气；手表自身 GPS 不可用时也能正常显示。

## 安装使用

1. 手机安装 `com.dsh.cockpit.bridge.apk`（Android 4.4 及以上）
2. 确保手机装有**小米运动健康**，并且手表已连接
3. 打开 App → 允许定位权限 → 点「启动同步」
4. 手表安装 **release** 版 rpk（`com.dsh.cockpit.release.1.6.0.rpk`，必须与 APK 同签名）
5. 手表打开「汽车HUD」，行驶时车速/天气应来自手机

## 注意

- 必须用 **release** 版 rpk；debug 版是 toolkit 的证书，和 APK 不匹配，interconnect 会拒绝
- App 是前台服务 + 常驻通知，Android 8+ 需要通知权限才能稳定运行
- 手机端如果拿不到卫星（室内），速度会是 0；地图/天气会退回网络定位
- 未在真机上验证；如果手表端收不到数据，检查：APK 与 rpk 的包名/签名是否一致、
  小米运动健康是否在后台存活、通知是否被系统杀掉

## 构建

```sh
cd android-app
./build.sh
# 产物 out/com.dsh.cockpit.bridge.apk
```

需要 `../android-sdk`（cmdline-tools + platforms;android-33 + build-tools;35.0.0）。
