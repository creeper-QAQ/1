# 技术审查与取舍

## 0.3.3 录像时的取景与空间速览

### 正确显示相机和引导

录制和显示共用一个 GL 上下文。切换到编码器后，上一版将视口设为录像尺寸，返回窗口时直接画网格，造成高分辨率屏幕上的线框挤在左下角。切换 EGL 表面不会替应用恢复原有视口，见 [eglMakeCurrent](https://registry.khronos.org/EGL/sdk/docs/man/html/eglMakeCurrent.xhtml)。这能解释位置错误。不同驱动下黑色背景的单独成因仍需真机追踪。

当前先将不带引导的相机图像写入编码器，恢复 EGL 读写表面后显式设置屏幕视口，重画彩色背景和线框。仅取景时也走相同的最终绘制步骤。每次开始取景、恢复或开始录制后短暂比较五处同帧 Y 亮度和未叠加的 GL 画面，最多六轮，间隔至少 350 毫秒。至少三处有亮度、对应图形像素近黑且连续两轮符合时，尝试使用相机 YUV 图像。两边都暗时不据此自动切换。手动切换复用同一传感器来源。兼容路径按行和像素步幅上传三个平面，用 IMAGE_NORMALIZED 变换对齐。缺 CPU 帧时不向录像提交过时图像，持续约 1.8 秒无帧后尝试恢复标准路径。

### 两种网格的依据

[ARCore 原始与完整深度对比](https://developers.google.com/ar/develop/java/depth/raw-depth)说明了完整深度的平滑插值与原始深度的逐点置信度。前者适合快速看轮廓，后者适合选取更可靠的观测。两种结果独立保存。没有上传处理或照片级空间合成。

- 速览使用有跟踪的相机、更新的完整深度时间戳、亮度和运动筛选。采样网格和复核相同。深度跳变大于 5.8 厘米加近端深度的 5.5%，或边长超过 6.6 厘米加近端深度的 7.7% 时不连面。新观察无需先等三个顶点各重复两次。文件标记为未验证。
- 同一次取景中把历史顶点变换回当前相机，检查视野和当前 Z 深度。三点都须与当前深度相差不超过 6.6 厘米加距离的 4.4%。将通过检查的三角形投影到采样格，用当前候选面质心测试重复区域。保留仍可见的旧面，只在未覆盖的有效格子补面。视角变化过大、深度异常、斜面或移动物体均可能引起重叠和漏面。停止录制后仍可投影，不再添面。
- 速览用定长数组，最多 104000 个顶点或 145000 个面。在更新时遍历已有顶点和面，长时间采集的性能与功耗未在物理手机测量。复核使用原有体素、时间与角度判断。速览不能写入复核节点，不能独立产生多角度结果，也不作为贴图工作台的输入。屏幕配色来自当前投影附近的采样状态，仅用于引导。
- 右上角俯视图按局部锚点的 X、Z 坐标绘制已采样深度点与位置痕迹，在 3–48 米的范围内随累计点扩展。显示的是投影，无法据此判断通行或障碍。

## 0.3.2 服务版本兼容

[ARCore 的状态说明](https://developers.google.com/ar/reference/java/com/google/ar/core/ArCoreApk.Availability)把设备不支持、未安装与服务过旧分开。SUPPORTED_APK_TOO_OLD 表示服务已安装且系统受支持，应用所需的服务版本高于本机版本。手机商店的展示版本、服务的版本名、Android 版本码、应用引用的 SDK 是不同的信息。

| 应用版本 | 官方 Android SDK 依赖 | 从签名 APK 读取的服务最低版本码 |
| --- | --- | ---: |
| 0.3.1 | com.google.ar:core:1.50.0 | 251150000 |
| 0.3.2、0.3.3 | com.google.ar:core:1.49.0 | 250330000 |

使用 [1.49.0 原厂库](https://github.com/google-ar/arcore-android-sdk/releases/tag/1.49.0)，重新编译取景、深度、姿态和编码功能。保留 SDK 自带的最低值，未重写 com.google.ar.core.min_apk_version。程序通过 PackageManager 分别读出当前用户安装的服务 versionCode 和自身合并清单中的服务最低版本码，两者用于显示诊断。启动决策由官方 API 做出，不把版本号的大小比较当成通过。保留配置下载、相机权限、Session 和实际深度能力检查。

若安装器返回取消且 SDK 最新一次检测仍是服务过旧，界面优先指出更新要求，保留原始异常名供反馈。只有检查页收到 SUPPORTED_INSTALLED 时才提供「进入深度扫描」快捷入口。点击后仍按正常流程新建项目、提示服务说明、按需请求相机并重新检测。

## 0.3.1 可选 AR 组件启动检查

0.3.0 在进入深度功能时直接请求安装。Google 的 [ArCoreApk 文档](https://developers.google.com/ar/reference/java/com/google/ar/core/ArCoreApk) 要求可选 AR 应用先检查支持状态。[启用指南](https://developers.google.com/ar/develop/java/enable-arcore) 还要求在创建会话之前通过 requestInstall 确认版本和设备配置。商店安装标志不能替代这两步。

- 读取当前用户下 com.google.ar.core 的版本和是否启用。检测到停用时先指向系统设置。主界面也提供只查询状态的入口。当前 APK 不请求联网权限，系统服务自身的配置或更新可能需要网络。
- checkAvailability 返回 UNKNOWN_CHECKING 时，前台每 300 毫秒复查，约 8 秒后停止等待。未知、超时、不支持均不拉起安装器。切后台取消待处理回调。只读入口不会调用 requestInstall 或创建相机会话。
- 进入扫描时仅对 SUPPORTED 系列值发起 requestInstall。安装器返回时若仍显示缺失或过旧，给予约 2.3 秒等待系统刷新，再使用 false 核实结果。若收到 [UnavailableUserDeclinedInstallationException](https://developers.google.com/ar/reference/java/com/google/ar/core/exceptions/UnavailableUserDeclinedInstallationException)，显示中断状态与后续操作。只有明确重试才重新发起请求。
- 检查通过后再创建会话、查询 isDepthModeSupported、启动相机和取景器。服务状态与实际取景能力分别标注。错误页只在点击时将诊断摘要复制到系统剪贴板。

## 0.3 通用空间与路径两侧视角

| 技术路线 | 现场价值与成本 | 使用边界 |
| --- | --- | --- |
| [ARCore Android 示例](https://github.com/google-ar/arcore-android-sdk) 与 [Raw Depth](https://developers.google.com/ar/develop/java/depth/raw-depth) | 通过已标定的内参、位姿、深度和置信度，降低自行实现 VIO 与深度估计的成本。设备需要运行服务，延迟、温升和重定位需真机测 | 自由空间可选。SDK 和服务适用各自条款。运行时检查设备和深度模式，失败时可退回普通相机 |
| [OpenCV](https://github.com/opencv/opencv) 与 CameraX | 多种设备可取景、录制、检查画质和局部跟踪。单目图像与手持方向不足以唯一确定距离 | 普通相机、沿线取景保留原有路线。平面图案和重复窗格会误导相似度判断 |
| [Open3D](https://github.com/isl-org/Open3D) RGB-D 融合、[COLMAP](https://github.com/colmap/colmap) 离线求解 | 有重建和对照价值，需额外原生依赖和离线时间。移植到手机还涉及内存、位姿一致性和功耗 | 本版使用局部体素索引和三角面。保留 PLY、相机信息和视频供后处理，没有集成这些求解器，也未验证自动对接 |
| 逐面选照与 [glTF Validator](https://github.com/KhronosGroup/glTF-Validator) | 在 CPU 上即可筛选候选照片，优先保留细节，无需训练。校验只覆盖数据结构 | 桌面端按观察位置与深度投影。只有可支持面使用照片，其他面保留采样色。尚未进行接缝优化和照片级漫游重建 |
| 可配置虚拟墙 | 只需步行路径与相机方向，可用于缺楼体数据的长路。成本低于全程保持局部深度定位 | 用于规划和补拍。相机瞄准不保证后方可见，不参与真实网格或立面归档 |

### 空间记录中的检查点

- ARCore 会话独占相机，经 [Frame 坐标变换](https://developers.google.com/ar/develop/java/depth/developer-guide) 将显示网格映射到深度纹理和 CPU 图像。屏幕和编码器分别绘制同一相机图像，仅屏幕叠加引导。编码要求 H.264、短边 720、长边 1280、30 fps，实际读回取决于设备。
- 采样网格竖屏 32 × 56，横屏转置。保留 0.24–7.5 米内的 Z 深度估计。只有亮度有效、邻域内有至少 102/255 的原始深度置信度、深度差小于 65 毫米加距离的 4.5% 才有局部支持。复核层必须在录制、跟踪正常、画质允许且原始深度时间戳更新时才累计。均为待标定的经验阈值。
- 使用首次跟踪位置的重力对齐锚点。每 4.8 厘米体素保留首个顶点。同一点两次观测间隔至少 115 毫秒。多角度还需从首次观察起至少 220 毫秒、基线大于 11 厘米、视线夹角约 3–75 度。屏蔽大深度跳变和长边。连面要求三个不同顶点均至少重复观察。限制 18 万点、30.5 万面，质心去重。未构建封闭实体。
- 桌面端同一 scanId 仅用最后的累计快照，三角形三个顶点都必须在画面内并通过深度检查，按像素面积和位置挑图。缺少对应时使用顶点色。遮挡判断仅采顶点，细小遮挡或运动目标仍可能串色。
- 道路两侧沿选定路径逐段平移，使用有向法线定义左右。依路网边长做 Dijkstra 搜索，单次最多 300 段。以带俯仰角的光轴射线和目标面求交。依赖有效航向、航向误差至多 14 度、定位误差小于较小侧距的 65%。只计清晰、相邻可关联、非重复且能归属的样本。二次位置与首次相距至少 2.5 米且至少达到当次定位误差的 1.6 倍，朝向还需相差 5 度以上。虚拟墙格与方向矩阵分别复评。

## 0.2 实景与增量重构

现场要分别回答路有没有走过、录像是否值得保留、墙上的哪些纹理有多视角证据，以及回到电脑后能否贴到正确的位置。每种输出采用独立的判定，仍需小范围实地标注验证。

| 路径与参考 | 兼容性与开发成本 | 采用结果和准确性边界 |
| --- | --- | --- |
| [AndroidX CameraX](https://github.com/androidx/androidx) 与 [PreviewView](https://developer.android.com/reference/androidx/camera/view/PreviewView) | 复用原录像、传感器、诊断和道路规则。取景内容通过显示后的预览取样，额外消耗 GPU 读回与 CPU | 相同坐标系直接绘图，无需改编码管线。预览裁切与原片不完全相同。清晰 JPG 再从视频解码复查 |
| [OpenCV](https://github.com/opencv/opencv) 的 [KLT](https://docs.opencv.org/4.x/dc/d6b/group__video__track.html)、ORB 与鲁棒单应性 | 使用 4.12.0 Android AAR。原生库显著增大包体，只保留 arm64 和 x86_64。无需安装 AR 服务 | 双向跟踪、相对旋转补偿和多视角几何能拒绝部分纯旋转和错误匹配。只能支持稀疏局部证据，无法揭示不可见空间 |
| [ARCore Depth](https://developers.google.com/ar/develop/java/depth/developer-guide) 与[设备表](https://developers.google.com/ar/devices) | 依赖设备、服务版本和运行时能力。深度与原生录像并行还要解决相机共享和热量 | 对稠密遮挡、深度和世界锚点有价值。当前不强制安装服务，也不假设特定机型有深度。未复刻商业产品的追踪算法 |
| [GraphHopper](https://github.com/graphhopper/graphhopper) 与 [OSM2World](https://github.com/tordanik/OSM2World) | 前者覆盖复杂路网寻路，后者适合 OSM 语义和几何底座。完整管线、路网预处理与输出对象重新编号会增加集成工作 | 小范围直接使用显式道路图和立面 ID，支持离线规划、未连通提示与逐面替换。放弃人行规则全覆盖、复杂屋顶地形及全局最短保证 |
| [OpenSfM](https://github.com/mapillary/OpenSfM) 与 [OpenDroneMap](https://github.com/OpenDroneMap/ODM) | 多图位姿和稠密重建需要更强重叠、算力与数据清洗。通勤视频的姿态和纹理变化难保证 | 保留原视频、时间戳和参考图供后续局部实验。现阶段不对不可靠的位姿作测量级拼接，也不启动大型训练 |
| [Pillow](https://pillow.readthedocs.io/en/stable/reference/ImageTransform.html)、[NumPy](https://github.com/numpy/numpy) 与 [glTF](https://github.com/KhronosGroup/glTF) | 桌面 CPU 可执行，免显卡推理和付费 API。手动四角给出可检查的对应关系 | 四点透视校正、边界羽化、基本色 UV、简单屋顶三角化与原型实例。整面图假设近平面，遮挡、反光和突出物仍要人工修订。输出由 [glTF Validator](https://github.com/KhronosGroup/glTF-Validator) 检查结构 |

### 可检查的实际判定

1. 取景长边缩到最多 512 像素。Shi–Tomasi 特征上限 240 个，双向光流回程偏差须小于 1.3 像素，过界、低纹理、过暗或过亮的观察不新增有效视图。录像未写入时不累计本次采集。超过约 0.5 秒不再显示陈旧叠加。省电档减慢取样，关闭档保留画质分析。
2. 将游戏旋转向量或绝对旋转向量换为相机基底，按估计焦距和屏幕方向生成射线。相对旋转补偿后，使用同一对时刻多点的极平面约束估计平移方向，检查正深度、角度、重投影残差和分布。至少 12 个内点，跨至少 3 个象限，夹角 2.2° 到 24° 之间。仅在同批近邻且深度比小于 1.32 的点连出小三角。深度单位为该次基线，绝不换算成米。姿态、焦距不可用或快速转动时停止新增多视角结果。
3. 光球优先指向欠缺多视角证据的局部特征群，跟随实际对应点。局部跟踪丢失即丢弃。回访筛选同一道路邻近位置和方向的 ORB 描述，候选距离 17 米内、方向差 26° 内，匹配需通过描述子比率和单应 RANSAC，至少 16 个内点及 3 个象限支持。只标记靠近历史多视角点且当前能匹配的局部特征，不能据此合并三维模型。最多从 80 份本地锚点选近邻，不处理大规模跨日闭环。重复窗户仍可能误匹配。
4. 底图采用局部东、北切平面近似。相机高度假设 1.55 米，按真北朝向与俯仰做向前射线，选 160 米内首个朝外且在楼高内的墙段。按位置精度进行东西南北扰动并改变航向，得到候选集合与一致性标记。没有 GPS、误差太大、朝向不可信或射线落空时不强行绑定。视野边缘、树木、地形、室内、透过玻璃或斜拍需人工改判。自动候选永不直接成为实拍贴图。
5. 每段按画质、匹配、人工标记和视角差异排序，限制解码尝试为 23 次，最多保留 10 张。对实际解码帧复查亮度、细节、64 位差分指纹。标记可以保留存在画质风险的参考，仍显示风险。单段去重，跨日增量由人工选择当前版本。低帧率时原片最近帧与分析样本偏差可能明显。
6. 首次从选定起点贪心遍历未服务边，遇到死端用 Dijkstra 在同一图中找距离最近的未服务边。补拍重用图，将缺方向、少于四个等分区中的三个有清晰关联样本的边和候选观察边放回任务。观察点从可通行边中点搜索，按距离、正视程度和楼体遮挡筛选。图过大时改用单立面搜索。不能据此认定整条道路都可安全到达。仅按显式路网或已走过的参考线连接，插值中点不会制造路口。

## 0.1 录像和方向基线

本项目服务步行道路拍摄。要回答的是某段路的哪个方向还缺清晰、有位置变化、可关联的视频。关于建筑背面、树后区域是否存在遮挡，没有相机几何和场景重建就不能判定。

## 检查过的开源方案

| 方案 | 核查结果 | 决策与成本 |
| --- | --- | --- |
| [OpenCamera Sensors](https://github.com/MobileRoboticsSkoltech/OpenCamera-Sensors/tree/f22c7c30f21f5ce4983f9516d534500e4864c71e) | 上游已归档，GPL v3。查看了 app/build.gradle、AndroidManifest.xml、sensorlogging/VideoFrameInfo.java、RenderScript 目录和 wrapper。目标与编译 SDK 29，构建插件 4.1.0，Gradle 6.6.1，JCenter，旧式共享存储。工具实际选择 Build Tools 29.0.2。 | 在 Ubuntu 24.04 因旧 RenderScript 编译器缺 libncurses.so.5 [失败](https://github.com/creeper-QAQ/1/actions/runs/50761650892)。换 Ubuntu 22.04、JDK 11、安装 libncurses5、取消 CI 专用签名环境后，固定同一提交、未改上游源码，原版 debug [编译成功](https://github.com/creeper-QAQ/1/actions/runs/50762100321)。未对原版做真机测试。即使能构建，仍需迁移存储和构建链、精简网络同步等组件、增加整套道路业务。保留可通过含 [baseline] 的提交消息触发的基线工作，不分发该 APK。 |
| [MARS Logger](https://github.com/OSUPCVLab/mobile-ar-sensor-logger) | GPL v3。Android 方案涉及 Camera2、OpenGL、MediaCodec、MediaMuxer 和独立子仓库。适合严控时间戳的记录。 | 接入自维护图形和编码管线会扩大测试面。参考分离传感器日志的思路，没有移植代码。 |
| [CameraX 官方示例](https://github.com/android/camera-samples/tree/154c954abc5c80dddf07d264319cf89a3e1ccda9/samples/camerax-takeavideo) | 核查 Recorder、QualitySelector、生命周期绑定和 Finalize。CameraX 能复用相机适配及编码流程。[官方说明](https://developer.android.com/media/camera/camerax/architecture)指出不同分辨率下可组合的输出流受设备限制。 | 采用 Apache 2.0 的 [CameraX 1.4.2](https://developer.android.com/jetpack/androidx/releases/camera) + Camera2Interop。用平台传感器、卫星定位和 AndroidX DocumentFile，缩小相机基础设施维护面。选定版本是本次构建基准。 |
| [OpenCV](https://github.com/opencv/opencv) | 光流与几何验证成熟。原生库需要相应的 ABI、页大小、包体和版本测试。 | 首版使用 Java 灰度处理和局部块匹配，避免额外原生库。大旋转、强透视、重复立面或运动前景是明显弱点。下一轮通过相同标注帧对比 ORB/KLT 与本版误报、召回、耗时。 |
| [OpenVINS Mobile](https://github.com/goldbattle/open_vins_mobile) | Android NDK、CMake、JNI、设备标定及配置文件。上游说明要求先校准设备。 | VIO 可改善相对位姿，但无法直接计算建筑表面可见性。增量成本包括标定、时间配准、漂移校正和跨批次重定位。留待电脑对照以后。 |

选型按依赖迁移工作量、数据可核对性与兼容风险判断。没有在同一台物理手机上测出这些方案的精度或速度排名。当前源码以 Java 17、Android Gradle Plugin 8.7.3、Gradle 8.9、SDK 35 构建，最低 API 26。普通相机不依赖账号、地图下载、GMS、ARCore 或云端推理。0.3 的深度模式另需设备端 AR 服务。首次从源码构建需获取依赖。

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
