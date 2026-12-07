# 通信协议（手机 ⇄ 手表）

手表快应用与手机 App 通过小米穿戴 `interconnect` 通信，消息体是 UTF-8 编码的 JSON 字符串。


## English summary

The watch quick app and the phone app exchange UTF-8 JSON over Xiaomi's `interconnect` channel.

Phone → watch (about every 200 ms):

```json
{"t":"p","v":45.2,"lat":30.12,"lon":120.12,"alt":12.0,
 "ax":0.1,"ay":9.7,"az":0.3,"sat":14,"satUsed":9,
 "rtt":62,"ok":1,"seq":128,"ts":1765000000000}
```

- `v` speed in km/h · `sat`/`satUsed` visible satellites · `rtt` round-trip latency in ms
- `ts` phone timestamp used to compute the RTT

Watch → phone acknowledgement:

```json
{"t":"a","seq":128,"ts":1765000000000}
```

## 前提

- 两端包名一致：`com.dsh.cockpit`
- 两端签名一致（同一套证书）
- 手机已安装并连接「小米运动健康 / 小米穿戴」

## 手机 → 手表

约每 200 ms 一条：

```json
{
  "t": "p",
  "v": 45.2,          // 车速 km/h
  "lat": 30.123456,   // 纬度
  "lon": 120.123456,  // 经度
  "alt": 12.0,        // 海拔 m
  "ax": 0.12,         // 加速度计 x（m/s²，含重力）
  "ay": 9.71,
  "az": 0.35,
  "sat": 14,          // 卫星总数
  "satUsed": 9,       // 参与定位数
  "rtt": 62,          // 手机侧算出的往返延迟 ms（-1 表示未知）
  "ok": 1,            // 1 = 已有定位
  "seq": 128,         // 序号，自增
  "ts": 1765000000000 // 发送时的手机时间戳（ms）
}
```

## 手表 → 手机（回执）

每收到一条 `p` 立刻回执：

```json
{ "t": "a", "seq": 128, "ts": 1765000000000 }
```

手机端收到回执后：

```text
RTT = System.currentTimeMillis() - ts
```

并把 `rtt` 带进下一条 `p` 消息，手表端显示为 `SAT 14/9 · SRC PHONE · 62ms`。

## 手表端行为

- `v` 用于刷新车速弧与车速数字
- `lat/lon` 用于取天气（仅在首次收到时拉取，之后每 10 分钟刷新）
- `sat/satUsed` 显示在状态行
- `rtt` 显示在状态行
- 数据源模式（自动 / 手表 / 手机）决定是否接受手机数据
