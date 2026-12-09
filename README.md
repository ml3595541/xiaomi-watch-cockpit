# 小米手表改汽车HUD仪表 · Cockpit for Xiaomi Watch

> 把小米手表变成汽车 HUD 仪表：一个跑在手表上的圆形仪表快应用（Vela / HyperOS），配套 Android 数据桥 App。
> 作者：**SnownyCC**

手表端显示车速、海拔、天气与行驶距离；手机端读取 GPS / 卫星 / 加速度，通过小米穿戴
`interconnect` 通道推给手表，解决部分固件不向 JS 快应用开放定位的问题。

---

## English

Turn a Xiaomi Watch into a car HUD. The watch app is a Vela / HyperOS quick app (developed on Watch S4,
S3/S5 expected to work) showing a HUD speedometer with a colour-zoned speed arc, altitude, weather and
trip distance, plus a data-source switch page and a QR download page. The Android bridge app reads the
phone's GPS, GNSS satellites and accelerometer and streams them over Xiaomi's `interconnect` channel
every 200 ms, reporting round-trip latency back to the watch.

- Watch UI: speed / altitude / temperature / data source / QR download
- Phone app: foreground service, satellite sky plot, permission page, keep-alive, latency
- Install: watch `release/com.dsh.cockpit.release.4.2.0.rpk`, phone `release/com.dsh.cockpit.bridge.4.2.0.apk`
- Requires Mi Fitness (`com.mi.health` / `com.xiaomi.wearable`) installed and connected
- Both sides share the package name `com.dsh.cockpit` and the same signing certificate
- The watch can use its own GPS or the phone's; the phone app can also run on a car head unit, where Mi Fitness must be installed and connected to the watch
- Author: SnownyCC · License: MIT

## 效果预览

![三页预览](design/hud-preview.png)

---


## 界面截图（326×326）

| 车速 | 海拔 | 温度 |
| --- | --- | --- |
| ![speed](design/ui-326/01-speed.png) | ![alt](design/ui-326/02-altitude.png) | ![temp](design/ui-326/03-temperature.png) |

| 数据源 | 下载 | 校准 |
| --- | --- | --- |
| ![source](design/ui-326/04-source.png) | ![qr](design/ui-326/05-download.png) | ![cal](design/ui-326/06-calibration.png) |


## 功能

### 手表端（Xiaomi Vela 快应用）

- **车速页**：HUD 科技风表盘，外圈速度弧（<70 绿 / 70–120 黄 / >120 红），光点沿弧流动，
  大号车速、行驶距离（长按清零）、状态行 `SAT 14/9 · SRC PHONE · 62ms`
- **右滑**：当前地点温度 + 天气（温度 / 体感 / 湿度 / 今日范围）
- **左滑**：海拔（气压计换算，GPS 高度兜底），0–3000 m 比例弧
- **再左滑**：速度校准页（放在最后），五个区间分别设置显示速度补正
- **双击车速页**：正常布局 ↔ 横屏布局（顺时针旋转 90°）
- **下滑**：数据源页，显示当前用手机还是手表 GPS，可切换「自动 / 手表 / 手机」，设置持久化
- **上滑**：下载页，扫描二维码下载手机端 App，附作者署名

### 手机端（Android）

- 前台服务读取 GPS 速度 / 经纬度 / 海拔 / 卫星 / 加速度，每 200 ms 推送一次
- 卫星天空图：方位角 + 高度角，按星座配色，实心表示参与定位
- 往返延迟（RTT）：手表回执后计算，显示 ms
- 权限页：定位、后台定位、通知、前台服务、唤醒锁、电池白名单，点击未授权项直接申请
- 保活：前台服务 + WakeLock + START_STICKY + 定时守护 + 开机自启 + 电池白名单
- 打开即自动运行，单按钮「启动 / 停止」切换

---

## 架构

```
┌─────────────┐   BLE / 小米穿戴   ┌──────────────┐   interconnect   ┌──────────────┐
│ 小米手表     │ ◄────────────────► │ 小米运动健康  │ ◄──────────────► │ 手机数据桥App │
│ Vela 快应用  │                    │ (手机)        │                  │ GPS/卫星/加速度│
└─────────────┘                    └──────────────┘                  └──────────────┘
```

关键约束（小米 `interconnect` 要求）：

1. 手机 App 与手表快应用的**包名一致**：`com.dsh.cockpit`
2. 两者**签名一致**：用同一套证书签名
3. 手机需安装「小米运动健康 / 小米穿戴」并与手表保持连接

---

## 为什么不制作横版

受 Vela 系统限制，横版无法正常显示：

- 平台没有屏幕方向 API，快应用不能把整个界面旋转 90°
- `transform: rotate` 在真机上会被裁切/错位（实测只显示一小块内容）
- 用「预旋转素材」重做虽然能画出来，但所有文字都必须做成图片，动态文字（城市名、天气、状态词、任意中文）无法显示，界面会残缺

因此只保留竖版，不再提供横版。

## 闪退 / 长时间退出（v2.9.0 已修复）

现象：使用手机数据约 4–5 分钟后应用退出；只用手表 GPS 不会。

原因有两层：

1. 手机互联每 200ms 一包（5Hz），每条消息多次刷新界面，还有高频回执，长时间运行把 JS 线程和原生消息队列压垮
2. 手表系统的自动锁屏时间最大 5 分钟，到点锁屏并关闭快应用

v2.9.0 的修复：

- 手机发送降到 4Hz（250ms）
- 每条消息只刷一次 HUD（100ms 节流）
- 回执降到 1 秒一次
- 每 3 分钟自动切到温度页停 2 秒再切回，重置系统的无操作计时，避免自动锁屏关掉应用
- 流光点改为固定元素，前后台定时器正确启停

实测：手机数据连续运行不再闪退。

## 更新日志

### v4.2.0（稳定版）

- 修复「未来 4 小时」页显示 undefined（补齐数据字段声明）
- 手机发送自适应降频：250ms 起，失败时自动加到 600ms，连续成功后再逐步收回
- 保活切页从 3 分钟改为 2 分钟，降低被系统锁屏关闭的概率
- 新增手表诊断回传：手机状态页显示「上次运行 X 秒 · 无错误 / 错误信息」
- 手表端与手机端统一 4.2.0（versionCode 520）

### v4.0.0

- 手表端与手机端统一 4.0.0（versionCode 500）
- 新增「温馨提示」页：权限、延迟、未连 App 限制、扫码下载说明
- 导航重构：
  - 下滑进入数据源，数据源再下滑回车速
  - 上滑进入温馨提示，再上滑进入下载页，再上滑回车速
  - 左右滑到最后一页后回车速，不再跳进数据源
- 修复「未来 4 小时」页显示 undefined（补齐数据字段声明），四行时间/天气/温度正常显示
- 空气质量按 AQI 分级配色，分钟降水按有无降雨配色
- 温度页流光弧按温度分区变色，英文标签下移避开圆环
- 海拔页恢复蓝色环，新增实时气压行（kPa / hPa / bar，双击切换）
- 车速三位数自动缩小字号，避免与圆环相交

### v3.11.0

- 手表端与手机端统一 3.11.0（versionCode 410）

### v3.10.x

- 新增「温馨提示」页，下滑顺序：数据源 → 温馨提示 → 扫码下载
- 提示内容：允许全部权限、手表延迟建议连手机、未连 App 功能受限、下滑扫码
- 提示页字号加大并居中：标题 36px，正文 34px，保证在圆环内
- 修复「未来 4 小时」页四行文本乱码（改为绝对定位）

### v3.9.0

- 「未来 4 小时」页重做：顶部 HOURLY 标题、四行列表（时间 / 天气 / 温度）
- 时间字号 18 → 22，时间与天气改为白色
- 行宽收窄，四行完整落在圆环内
- 分钟降水与空气质量两行互换位置并上移
- 空气质量按 AQI 分级变色：优（绿）、良（黄）、轻度污染（橙）、中度污染（红）、重度污染（紫）、严重污染（深红）
- 分钟降水：无降水绿色，有降水蓝色
- 手机端上报 AQI 数值，手表端负责计算颜色

### v3.8.x

- 「未来 4 小时」页改为四行列表，修复卡片乱码 / 不显示
- 温度页英文标签下移，避免与流光圆环相交
- 温度页大字号 160 → 150，整体内容下移

### v3.7.1

- 温度区间配色调整：0–18° 浅蓝、18–26° 绿、26–32° 黄、32–41° 红、≥41° 深红（<0° 深蓝）
- 温度弧与流光点按温度实时变色
- 修复「未来 4 小时」页不显示的问题（模板改为显式卡片绑定）
- 海拔页字号调整，保证气压值完整显示

### v3.7.0

- 温度页新增流光弧（-50°～50°，270°），颜色随温度区间变化
- 海拔页恢复蓝色环（线宽 8）
- 新增实时气压行，默认 kPa，双击可在 kPa / hPa / bar 之间切换
- 移除「气压计 · 实时」状态行
- SPEED 标题下移，不再压在圆环上
- 三位数车速自动缩小字号（220 → 170），避免与圆环相交

### v3.6.x

- 新增「未来 4 小时」页：2×2 卡片、空气质量、分钟降水
- 天气改为双通道：手机端每 30 分钟拉取并转发给手表，手表端无数据时用 Open-Meteo 兜底
- 天气默认使用 Open-Meteo
- 页面顺序调整为：未来 4 小时 ← 温度 ← 车速 → 海拔 → 校准
- 数据源页上滑改为返回车速页
- 全局文字改为亮色，温度页城市/体感/湿度字号放大
- 手表端不再内置天气服务 Key

### v2.9.0

- 修复手机数据 4–5 分钟后闪退（降频 + 合并刷新 + 定时切页保活）
- 车速字号 176 → 220，三位数完整显示
- 移除车速页 SAT/SRC 状态行，行驶距离下移
- 车速变化平滑过渡、切页淡入
- 手表 / 手机统一 2.9.0（versionCode 290）

### v2.8.1

- 手机发送 4Hz、HUD 100ms 节流

### v2.7.0

- 每条消息只刷一次 HUD，回执降到 1 秒

## 速度校准

GPS 速度与车上机械仪表常有偏差。车速页右滑进入「速度校准」，按五个区间分别设置补正值（0–30 km/h）：

| 区间 (GPS) | 作用 |
| --- | --- |
| 10 – 30 | 该区间显示速度 += 校准值 |
| 30 – 60 | 同上 |
| 60 – 90 | 同上 |
| 90 – 120 | 同上 |
| 120 – 150 | 同上 |

- 区间按**原始 GPS 速度**判断，显示速度 = GPS 速度 + 对应校准值
- 用 `−` / `+` 调整，范围 0–30，自动保存到 `storage`
- 校准只影响显示（表盘数字、速度弧、颜色区间），不影响里程累计

## 定位说明

- 手表端可获取定位，也可配合手机端 app 使用获取 GPS 定位
- 手机端可安装在车机上，获取车机端的 GPS 定位数据
- 如安装在车机端，**请一定安装小米运动健康，并用小米运动健康连接手表**，不然无法获取数据
- 部分手表端固件无法获取 GPS 定位，请配合使用手机端软件获取

## 兼容性（小米手表 S3 / S4 / S5）

手表端是标准 Vela 快应用，理论上同平台通用，但**目前只在 S4 上做过开发**：

| 型号 | 屏幕 | 定位 API | 气压计 | 预期 |
| --- | --- | --- | --- | --- |
| Xiaomi Watch S3 | 466×466 | ✅ 支持 | ✅ 支持 | ✅ 理论可用，未真机验证 |
| Xiaomi Watch S4 | 466×466 | ✅ 支持 | ✅ 支持 | ✅ 已验证 |
| Xiaomi Watch S5 | 466×466 | ✅ 支持 | ✅ 支持 | ✅ 理论可用，未真机验证 |

说明：

- 设计基准宽度 466，三款屏幕分辨率一致，表盘不需要重排
- 定位支持来自小米 Vela 官方支持明细（S3/S4/S5 均支持 `geolocation`）
- 手机互联依赖小米穿戴 App 的 SDK 版本，S3/S5 的固件可能对第三方快应用限制不同，需实测
- 若在小屏/异形屏上出现裁切，可改 `src/manifest.json` 的 `designWidth`

---

## 快速开始

### 1. 安装手机端

下载 `release/com.dsh.cockpit.bridge.4.2.0.apk`（Android 4.4+），或扫描手表「上滑下载」页二维码：

> 手机 APK 文件名带版本号（如 `com.dsh.cockpit.bridge.3.2.0.apk`），旧版本会保留，方便回退。

<https://pan.quark.cn/s/cdf114eed4e4?pwd=iLJk> （提取码 `iLJk`）

安装后打开 App：

1. 允许定位权限（权限页里把未授权的都点一遍）
2. 建议点「电池白名单」
3. 确认「手表连接：已连接」，保持小米运动健康在后台运行

### 2. 安装手表端

用 AstroBox / 表盘自定义工具 / 米坛客户端侧载 `release/com.dsh.cockpit.release.4.2.0.rpk`。

> ⚠️ 必须安装 **release** 包：手机互联要求两端签名一致，debug 包用的是工具链证书，会连不上。

### 3. 使用

- 左滑海拔、右滑温度、下滑数据源、上滑下载二维码
- 车速页会显示数据源（PHONE / WATCH）与手机往返延迟

---

## 目录结构

```
cockpit-watch/
├── watch/                 # 手表端 Vela 快应用
│   ├── src/
│   │   ├── manifest.json
│   │   ├── pages/index/index.ux   # 全部页面与逻辑
│   │   └── common/images/         # HUD 底图、光晕、二维码、图标
│   ├── tools/gen_assets.py        # 生成 HUD 素材 / 图标
│   ├── tools/gen_hud.py           # 生成 HUD 底图与预览
│   └── package.json
├── phone/                 # 手机端 Android 数据桥
│   ├── src/com/dsh/cockpit/
│   │   ├── MainActivity.java      # 状态页 + 权限页
│   │   ├── BridgeService.java     # 前台服务、GPS、卫星、SDK 上报
│   │   ├── SkyView.java           # 卫星天空图
│   │   └── KeepAliveReceiver.java # 开机 / 定时守护
│   ├── res/drawable/ic_launcher.png
│   ├── AndroidManifest.xml
│   └── build.sh
├── design/                # UI 预览图
├── docs/PROTOCOL.md       # 通信协议
├── release/               # 预编译 rpk / apk
└── README.md
```

---

## 构建

### 手表端

需要 Node.js 与 `aiot-toolkit`：

```sh
cd watch
npm install
export HOME="$PWD/home"          # aiot-toolkit 需要可写的 HOME
npx aiot build                   # debug 包
npx aiot release                 # release 包（需 sign/ 证书）
```

签名证书放在 `sign/private.pem` 与 `sign/certificate.pem`，且必须与手机 APK 使用同一套。

### 手机端

需要 Android SDK（platform 33 + build-tools 35）与 JDK：

```sh
cd phone
# 小米穿戴 SDK（xms-wearable-lib_1.4_release.aar 中的 classes.jar）放到 libs/xms-wearable.jar
# 官方开发包：https://cdn.cnbj3-fusion.fds.api.mi-img.com/quickapp-vela/interconnect_dev_test_demo.zip
export SIGN_DIR=../watch/sign
./build.sh
```

> 仓库不包含小米官方的 `xms-wearable-lib`（版权归小米），请从官方 interconnect 开发包获取。

---

## 通信协议

手机 → 手表（每 200 ms）：

```json
{"t":"p","v":45.2,"lat":30.12,"lon":120.12,"alt":12.0,
 "ax":0.1,"ay":9.7,"az":0.3,"sat":14,"satUsed":9,
 "rtt":62,"ok":1,"seq":128,"ts":1765000000000}
```

手表 → 手机回执：

```json
{"t":"a","seq":128,"ts":1765000000000}
```

- `v` 车速 km/h，`sat/satUsed` 卫星数，`rtt` 手机侧往返延迟(ms)，`ts` 发送时间戳
- 手机收到回执后计算 `RTT = now - ts`，随下一条数据回传，手表显示在状态行

详见 [docs/PROTOCOL.md](docs/PROTOCOL.md)。

---

## 已知限制

- 只在 Xiaomi Watch S4 上开发，S3/S5 未真机验证
- 部分手表端固件无法获取 GPS 定位，请配合使用手机端软件获取
- 天气依赖 Open-Meteo / BigDataCloud（免 key），需要手表联网
- 手表温度传感器没有公开 API，「表体温度」无法读取，温度页显示的是室外天气
- 手机端依赖小米穿戴 App，无法绕过
- Android 4.4 是最低编译目标，但小米运动健康本身可能要求更高版本

---

## 作者

**SnownyCC**

## License

[MIT](LICENSE)
