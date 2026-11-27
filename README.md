# 频谱分析仪 · Spectrum Analyzer

一款 Android 实时频谱分析应用：麦克风采集 + FFT 频谱/瀑布图，融合加速度计与陀螺仪做运动增强检测，支持局域网双机同屏、CSV/PNG 数据保存。

- **作者**：TRAE CN
- **模型**：DeepSeek V4.1 Flash
- **版本**：1.3

## 功能

- **0–32 kHz 实时频谱**：64 kHz 采样、4096 点 FFT，频谱曲线 + 瀑布图 + 峰值游标；设备不支持 64 kHz 时自动回退到 48 kHz。
- **可调频率范围**：4k / 8k / 12k / 16k / 24k / 全频段(32k)，频谱与瀑布图同步缩放。
- **传感器增强**：加速度计 + 陀螺仪判断静置 / 手持 / 移动，区分机械振动与空气传声。
- **测量工具**：峰值保持、冻结对比、动态范围与底噪调节、WAV 录音。
- **数据保存**：滚动缓存最近 300 帧 × 128 频带，保存为 CSV（时间戳、峰值频率、峰值 dB、RMS、各频带 dB）；频谱图可导出为 PNG（含时间、采样率、范围标注），Android 10+ 保存到 `下载/SpectrumAnalyzer/`。
- **局域网联机**：UDP 广播自动发现主机，TCP 传输量化频谱帧；主设备进入即自动分析并用宫格同时显示本机与从设备，可切换「仅频谱 / 仅瀑布图」；从设备在点击「连接」或「自动发现」后才开始采集发送，也支持手动输入主机 IP。
- **主页与设置**：Apple App Store Today 风格主页（Hero 卡片、工具卡片、最近录音、底部导航）；设置页可配置设备名称、TCP/发现端口、默认频率范围与峰值保持。

## 技术栈

- Kotlin 2.0.21，传统 View 自绘（无 Compose）
- AGP 8.7.3 / Gradle 8.14.6
- compileSdk 35，minSdk 26
- FFT、自绘 Canvas 图表、AudioRecord、SensorManager、TCP/UDP Socket

## 目录结构

```
app/src/main/java/com/example/spectrumanalyzer/
├── HomeActivity.kt          # 主页
├── MainActivity.kt          # 实时分析页
├── LanActivity.kt           # 局域网联机
├── SettingsActivity.kt      # 设置
├── audio/                   # AudioRecord 采集
├── dsp/                     # FFT 与频谱分析
├── export/                  # CSV 保存 / 文件分享
├── lan/                     # UDP 发现 + TCP 帧传输
├── render/                  # 自绘视图（频谱/瀑布/传感器波形）
├── sensor/                  # 运动分析
├── settings/                # 偏好设置
├── util/                    # 色图
└── wav/                     # WAV 写入
```

## 构建

需要 JDK 17 与 Android SDK 35（platform 35 + build-tools 35.0.0）。

```bash
# 配置 SDK 路径
echo "sdk.dir=/path/to/android-sdk" > local.properties

# 编译 Debug APK
./gradlew assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 局域网使用

1. 两台设备连接同一 Wi-Fi。
2. 主设备：首页 → 局域网联机，默认主机模式，进入后自动开始采集并监听。
3. 从设备：首页 → 局域网联机 → 「从机」→ 输入主机 IP 点「连接」，或点「自动发现」；此时才开始采集并发送。
4. 主设备宫格中同时显示本机与从设备的实时频谱/瀑布图、峰值与连接状态，可切换「仅频谱 / 仅瀑布图」。

> 若网络关闭了广播，可在设置中确认两台设备的「设备发现端口 / 数据传输端口」一致，并改用主机 IP 手动连接。

## 设置项

| 设置 | 说明 |
| --- | --- |
| 设备名称 | 联机时显示的名称 |
| 数据传输端口 | TCP 频谱帧端口，默认 8902 |
| 设备发现端口 | UDP 自动发现端口，默认 8901 |
| 默认频率范围 | 进入分析页时的初始显示范围 |
| 默认开启峰值保持 | 分析页初始是否显示峰值保持 |

## 说明

本项目为演示/工具类应用，频谱数据仅供参考，不作为专业测量仪器使用。

---

作者：**TRAE CN** · 模型：**DeepSeek V4.1 Flash**
