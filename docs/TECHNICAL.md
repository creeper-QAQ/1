# 技术审查与取舍

本项目服务步行道路拍摄。要回答的是某段路的哪个方向还缺清晰、有位置变化、可关联的视频。关于建筑背面、树后区域是否存在遮挡，没有相机几何和场景重建就不能判定。

## 检查过的开源方案

| 方案 | 核查结果 | 决策与成本 |
| --- | --- | --- |
| [OpenCamera Sensors](https://github.com/MobileRoboticsSkoltech/OpenCamera-Sensors/tree/f22c7c30f21f5ce4983f9516d534500e4864c71e) | 上游已归档，GPL v3。查看了 app/build.gradle、AndroidManifest.xml、sensorlogging/VideoFrameInfo.java、RenderScript 目录和 wrapper。目标与编译 SDK 29，构建插件 4.1.0，Gradle 6.6.1，JCenter，旧式共享存储。工具实际选择 Build Tools 29.0.2。 | 在 Ubuntu 24.04 因旧 RenderScript 编译器缺 libncurses.so.5 [失败](https://github.com/creeper-QAQ/1/actions/runs/50761650892)。换 Ubuntu 22.04、JDK 11、安装 libncurses5、取消 CI 专用签名环境后，固定同一提交、未改上游源码，原版 debug [编译成功](https://github.com/creeper-QAQ/1/actions/runs/50762100321)。未对原版做真机测试。即使能构建，仍需迁移存储和构建链、精简网络同步等组件、增加整套道路业务。保留可通过含 [baseline] 的提交消息触发的基线工作，不分发该 APK。 |
| [MARS Logger](https://github.com/OSUPCVLab/mobile-ar-sensor-logger) | GPL v3。Android 方案涉及 Camera2、OpenGL、MediaCodec、MediaMuxer 和独立子仓库。适合严控时间戳的记录。 | 接入自维护图形和编码管线会扩大测试面。参考分离传感器日志的思路，没有移植代码。 |
| [CameraX 官方示例](https://github.com/android/camera-samples/tree/154c954abc5c80dddf07d264319cf89a3e1ccda9/samples/camerax-takeavideo) | 核查 Recorder、QualitySelector、生命周期绑定和 Finalize。CameraX 能复用相机适配及编码流程。[官方说明](https://developer.android.com/media/camera/camerax/architecture)指出不同分辨率下可组合的输出流受设备限制。 | 采用 Apache 2.0 的 [CameraX 1.4.2](https://developer.android.com/jetpack/androidx/releases/camera) + Camera2Interop。用平台传感器、卫星定位和 AndroidX DocumentFile，缩小相机基础设施维护面。选定版本是本次构建基准。 |
| [OpenCV](https://github.com/opencv/opencv) | 光流与几何验证成熟。原生库需要相应的 ABI、页大小、包体和版本测试。 | 首版使用 Java 灰度处理和局部块匹配，避免额外原生库。大旋转、强透视、重复立面或运动前景是明显弱点。下一轮通过相同标注帧对比 ORB/KLT 与本版误报、召回、耗时。 |
| [OpenVINS Mobile](https://github.com/goldbattle/open_vins_mobile) | Android NDK、CMake、JNI、设备标定及配置文件。上游说明要求先校准设备。 | VIO 可改善相对位姿，但无法直接计算建筑表面可见性。增量成本包括标定、时间配准、漂移校正和跨批次重定位。留待电脑对照以后。 |

选型按依赖迁移工作量、数据可核对性与兼容风险判断。没有在同一台物理手机上测出这些方案的精度或速度排名。当前源码以 Java 17、Android Gradle Plugin 8.7.3、Gradle 8.9、SDK 35 构建，最低 API 26。没有账号、地图下载、GMS、ARCore、在线推理或云端上传。首次从源码构建需获取依赖。

## 从录像到任务

1. 录制采用默认后置相机与 Recorder。启用 Preview + VideoCapture + ImageAnalysis。绑定被拒绝时尝试同档双路并对预览低频取样，然后尝试较低画质。[RecordingStats](https://developer.android.com/reference/androidx/camera/video/RecordingStats) 报告写入后才显示已开始。若收到 [ERROR_NO_VALID_DATA](https://developer.android.com/reference/androidx/camera/video/VideoRecordEvent.Finalize) 或开启后长期没有字节，前台尝试一次双流降档。运行中途相机故障会提示检查，必要时重新选择画质。以文件视频轨为准，默认没有声音。
2. 画质分析在单线程运行，常温下两次取样至少间隔 350 ms，队列只留最新帧。主路径从 Y 平面取 320 × 180，备用路径对预览位图计算亮度。图像宽高比、曝光和缩放会影响阈值。直方图两端比例、平均亮度、标准差、局部拉普拉斯均方根和近期细节基线一起判断风险。大面积天空或白墙可能误报。
3. 将画面分成 6 × 4 块，在每块选局部纹理点，比较邻帧小窗绝对差，剔除非唯一匹配。至少 4 个位移相容点，分布于 3 个以上区域，才视为有相邻关联。该指标无法代表面积重叠率。平均亮度变化很小、位移过小、同一定位时刻、近重复指纹等均受到限制。
4. 参考线取首段可接受的单向 GNSS 轨迹，保存 WGS84 原点及局部东、北、沿程米数。默认最小段长 12 米，按最大有效定位误差加宽，等分避免过短尾段。轨迹断点、明显折返和太短的首遍可能无法建线。只有已定位的路径范围能分析，参考线锁定后不会随追加视频延长。可从录像记录手动重建。
5. 按到折线距离投影，用最近局部切线固定正向。后摄光轴取设备 −Z，屏幕滚转不会改变该物理方向。旋转向量在磁北坐标下计算水平朝向，按位置与日期加入磁偏角。俯仰过大、精度未知、朝向误差大、靠近桶边界或路口归属有歧义时降低可信度。相对校准仅作界面辅助。查看 [Android 坐标系](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview) 与 [旋转向量](https://developer.android.com/reference/android/hardware/SensorEvent)。
6. 每格至少两份非重复的有效证据，沿程间距至少为 3 米及两次较差精度的 1.4 倍中的较大值。至少一份报告移动速度达到 0.35 m/s，至少一份有 1.5 px 以上匹配运动。原地旋转、重放同帧、定位不可信或新增视频文件本身不构成通过条件。仍可能因 GPS 漂移、移动行人、强重复纹理产生假阳性。每格最多保存 49 个代表样本供追溯，原始采样表全部保留。
7. 以同一道路、方向、状态及风险原因合并连续格。稳定单元 ID 由参考批次、格号和方向组成。区间拆分后任务使用首格 ID，完整关联以 cellIds 为准。按缺失、质量、位置和不确定性加权，再考虑连续长度。未按用户当前位置规划行走路线。豁免单独计数。每次追加、删除、改变目标、重设参考线都会从可读批次重算。历史差值采用同一当前规则回放各批次，人工复核项不会因新视频而静默消失。
8. 前台录制，暂停封装为独立 MP4。监听系统热状态和剩余空间，降采样、警告或提前终止。启动进入道路时扫描未完成会话并用 MediaExtractor 重读容器。仅可读且有视频样本的批次进入分析。强杀进程时末段可能无法挽回。

## 需要现场验证的关键假设

Android [相机时间源](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#SENSOR_INFO_TIMESTAMP_SOURCE) 可能是 UNKNOWN。[CaptureResult](https://developer.android.com/reference/android/hardware/camera2/CaptureResult#SENSOR_TIMESTAMP) 与输出 MP4 的起始 PTS 不能靠相同帧号拼接。当前关联使用分析回调附近的最新姿态和位置，保留单调时间、独立图像时间和 MP4 样本 PTS。没有测量端到端延迟、曝光中心、滚动快门或视频稳像裁切。若要提高精度，应先通过可见时间码或可控闪光和陀螺运动做离线配准。

一个 8 米误差的位置足以混淆相邻支路。请为平行道路分别建任务。先在 30–100 米的小样上标出真实方向缺口，再比较位置阈值、规则满足率、遗漏召回、误报和未能判断比例。引入三维估计时可在 Sample 与 Coverage 之间添加几何证据处理，单独输出特征重投影误差和视差，不复用道路格的通过标记。
