# 导出与复核

## 高程与恢复

新版 AI 包新增 SOURCES.txt、scene.json 的 terrain 和墙面起止与屋顶高度、道路端点高度。带地形时 scene.obj 含按同一网格对角线划分的三角面，trajectory.csv 也提供 ground_z_m 与 camera_z_m。单位与局部坐标说明见[地形说明](TERRAIN.md)。定位点落在网格外时，高度沿用边界值。原始数据里 campus.geojson 的 roadlensTerrain 为网格本体。

空白项目可从本应用导出的 AI 包读取底图、围栏、地形和楼高校正。只解析固定名称的包头条目，不展开其他文件。不会从 ZIP 还原原片、参考照片、轨迹和覆盖进度。

## 电子围栏

项目开启围栏时，0.4.1 随结构化导出写入 fence.geojson。原始录像目录保存 fence_at_capture.geojson 和 fence_samples.csv。AI 包按导出时围栏对照片和可信定位分别写入 fenceAtExport、fence_at_export。地图瓦片和服务密钥不会入包。见[字段约定](FENCE.md)。电脑校验工具兼容无围栏的 0.4.0 ZIP。

## 街区导出

0.4.0 首页的「新建实景项目」支持两种输出。「导出 AI 包」会写入单一 ZIP，文件清单和相机约定见[街区指南](WORLD.md)。它包含参考图、位姿估计、几何体、人工贴图、轨迹和计划，不含原始 MP4 或卫星图。电脑可用 [check_world.py](../tools/check_world.py) 验证引用。

「导出原始数据」延续下述目录结构。新增 heights.json 记录按建筑修正后的高度，optics.csv 按采样单调时间记录旋转时间、归一化估算焦距和相机到东、北、上的九个矩阵元素。缺失方向数据时该文件可能仅有表头。references/index.json 保留候选、归档修订和人工贴图的四角标注。原始目录导出与 AI 包适用的检查工具不同。

在自由空间项目页点「导出素材」，在道路页点「导出数据」。系统目录选择器允许选择有写入、读回权限的目录。默认包含视频、结构化文件和小图。仅导出报告时不带 GPS 表，但地标、道路名和文件标识仍可能敏感。若目标是网盘提供器，数据可能由该提供器上传。建议使用手机本地新建的文件夹。也可在「录像记录 → 另存原片」仅输出单个 MP4。操作期间保持前台。

每次导出独立目录 RoadLens-时间-随机码，逐个文件流式写入、读取并计算 SHA-256。全数成功后再写 export_manifest.json 并回读。如果目标提供器自动追加扩展名，会先校正目标文件名。无法保留名称时中止并提示改选目录。原片从不覆盖。系统目录拒绝、容量不足或目标文件无法读回时保留本机原始数据。可以重新选目录。失败的导出可能留下部分文件，缺少完整清单的目录请勿作为唯一备份。

## 空间与虚拟墙

出于格式兼容考虑，自由空间沿用 roads/项目内ID/sessions/片段ID 的目录结构。`road.json` 中 free 为 true 时，空间坐标不依赖任何地理原点。下表中的片段文件均在相应 sessions 子目录内。

| 文件 | 含义 |
| --- | --- |
| space_report.json、report.md | 各段原片可读性、质量采样、拍摄风险和补拍建议。newMulti 只比较同一 scanId 的前后两段。保留旧版模型统计字段，新拍摄不写模型 |
| space.json | guideOnly 为 true。guideObservations 是本段有可用连续深度的引导采样次数。newMarks 和 cumulativeMarks 记录新增与累计的重复取景标记数。trackedSamples 是跟踪有效且开始处理深度的采样次数，depthMisses 记录分析时图像暂不可用或整帧深度为空的次数，trackingBreaks 统计跟踪从有效转为无效的次数。lastVisibleGroups 记录最后有效视野内成片的待补区域数，−1 表示无法判断。以上均不能换算为面积覆盖率 |
| poses.csv | AR 跟踪有效时的稀疏位姿和相机内参。frame_ns 为 CPU 图像时间，elapsed_ns 为本机单调计时，take_ms 为相对片段时间 |
| depth.csv | 当前可见范围的深度点数、原始深度支持点数、多角度点和引导统计。framed_visible、pending_visible 是当前采样网格中的已取景与待补三角形数。pending_groups 为待补连通区域数。guide_eligible 和 raw_eligible 分别代表引导和原始深度门槛 |

0.3.6 在 `space.json` 增加以下诊断。旧记录可能没有这些字段，耗时 −1 表示未测得。

| 字段 | 计时或计数范围 |
| --- | --- |
| previewTrackingMs、previewDepthMs、previewPlaneMs | 从创建 AR 会话前至首次跟踪、有效采样深度、贴面网格数据就绪的毫秒数。同次会话的续拍沿用起点 |
| firstOutlineMs、firstNewWhiteMs | 从本段开录至首次新增淡线、首次新增白线就绪的毫秒数。不计屏幕合成延迟 |
| analysisAttempts、analysisMeanMs、analysisPeakMs | 本段分析尝试次数、平均及最大耗时，含相机图像读取，不含编码提交与最终绘制。成片帧率看 session.json 的 avgFps |
| planeSampleFrames、peakPlaneSamples、planeReadErrors | 本段有平面匹配的分析帧数、单次最多匹配采样点数、读取平面遇到异常的次数 |
| frontScheduled | 本段安排过彩边的三角面数。与实际显色次数、重建质量或覆盖面积无对应关系 |

浅蓝线、彩边、白线、光球和小地图只用于实时取景。0.3.4 不再为新录制生成 overview.ply、room.ply 或配对的深度贴图。参考图来自原片。视频编解码和分析采样异步，submittedFrames 表示提交到编码器的帧数，yuvFrames 表示其中使用兼容模式的帧数，实际可读帧数以 session.json 为准。

| 沿线设置 | 含义 |
| --- | --- |
| corridor.json | 沿线项目设置。路网两端、按路径方向排序的边、左右距离、墙高、相机高度。坐标原点及端点用于识别路径变化 |
| virtual_walls.json | `virtual_target_not_surface` 的 panels 含边、侧别、本地东/北端点、从低到高的三格。state 0 缺证据、1 有合格样本、2 多角度。first 和 other 为片段ID@相对毫秒。关闭时仅保留停用标识 |

深度模式中视频和日志 使用不同的时间表示。EGL 把相机时间增量加到编码开始时的单调时钟，最终视频时间从 MP4 样本表读取。不能假定 CPU 分析、相机纹理、深度和成片每帧严格同步。深度贴图依赖相同采样时机的照片及其投影信息，不用 MP4 帧序号冒充相机帧号。使用真实几何的 GLB 工作流见[空间说明](SPACE.md)。

## 沿线结构化导出目录

| 相对路径 | 解释 |
| --- | --- |
| project.json | 当前项目的稳定 ID、显示名、创建时间。每次选择一条道路导出 |
| roads/道路ID/road.json | 道路名、起终点、通行说明、目标方向位掩码、请求画质、分段设置、人工豁免 |
| reference.json | 道路目录下的参考轨迹。无法建线时没有此文件。原点为 WGS84，折线各点为局部近似东、北、沿程米数 |
| coverage.json | 方向单元、观察与拒绝数量、有效帧引用、位置跨度、原判定与豁免后状态、按当前规则逐遍回放得到的历史差值 |
| reshoot_tasks.json | 合并区间、单元 ID、优先级、原因和动作。低置信度复核用批次 ID 与近似时刻定位 |
| rules.json、report.md | 算法版本及阈值、手机和电脑均可阅读的中文报告 |
| sessions/批次ID/session.json | 开始墙钟、单调时钟、封装状态、实际轨道宽高、旋转、帧数、PTS 范围、平均帧率 |
| video.mp4 | 每段未二次压缩的无声原片，方向根据容器旋转信息播放 |
| camera.json、camera_frames.csv | 相机 ID、请求画质、时间源、可获得的镜头资料及每次相机结果。焦距 mm、对焦屈光度、曝光 ns、ISO、裁切、防抖、物理 ID。逻辑相机可能切换镜头 |
| video_frames.csv | MediaExtractor 读取的视频轨压缩样本序号、PTS 微秒及关键同步样本标志。按读取顺序列出，含 B 帧时可能与显示顺序不同 |
| gps.csv | 卫星定位，elapsed_ns 为开机单调纳秒，utc_ms 为定位墙钟毫秒，经纬度为度，精度和高度为米，速度 m/s，行进方向为度 |
| imu.csv、orientation.csv | Android 设备坐标系下陀螺仪 rad/s、加速度计 m/s²、xyzw 四元数、精度、后摄光轴磁方位或相对角、俯仰。relative 记录不提供绝对北向 |
| quality_samples.csv | 分析样本时间、最近定位、真北朝向估计、角速度、灰度指标、匹配点与分布、画面位移、重复、风险、指纹、缩略图名和耗时 |
| keyframes/ | 可选的相机分析参考 JPEG。大致每 2.4 秒一张，持续低质量时放宽到 6 秒。仅用于认路，非原位姿估计输入 |
| marks.csv、diagnostics.json | 人工标记时间、编号、实际样本和回调数量、耗时、写入状态和异常 |
| export_manifest.json | 根目录输出清单，包含期望相对路径、实际保存名、大小和 SHA-256。不递归包含自身 |

表中从 reference.json 开始省略道路前缀，从 video.mp4 开始省略道路和批次前缀。空值和 NaN 表示未知。人工豁免不计入通过数。方向位从低至高按前、右前、右、右后、后、左后、左、左前排列。

## 时间如何对应

- 传感器用 elapsedRealtimeNanos 同一时间基准。样本 take_ms 按分析时刻减去实际 Start 回调起点，适合查找片段附近画面。人工标记同理。
- 相机帧时间保留独立字段。只有时间源为 REALTIME 时才允许与系统单调时钟做近似比较。画质取样来自相机分析流或预览，预览路径没有硬件帧时间。
- 视频时间以实际 PTS 为准。当前没有求解分析帧到视频帧的精确映射，也未验证手机端磁力计、IMU 和相机之间的偏移。请勿按 CSV 行号对齐或把出厂内参直接用于裁切后的录像。
- 若要在电脑上继续处理，首先复制完整目录。执行 `python tools/verify_export.py "导出目录"` 可检查文件、字节数、校验值和 PTS 表条数。安装 FFmpeg 后可追加 `--decode` 读取各视频首帧。该工具不会修改视频，也不评价重建效果。

## 实景与建模新增项

| 路径 | 内容 |
| --- | --- |
| campus.geojson | 项目原始底图，存在时随结构化数据导出，可能含定位和自定义属性 |
| roads/道路ID/scene.json | 带原点的东、北米制坐标，墙段与高度来源、路段、实例和确认过的参考面 ID。无底图和可用参考线时没有这个文件 |
| roads/道路ID/itinerary.json | 模式、起点、按顺序的边和端点、可用样本区数量、方向任务、未连接任务数 |
| sessions/批次ID/surface.csv | 预览尺寸、估计焦距、姿态可用标志、画质、跟踪点及本地状态。0 待采，1 清晰，2 本次多视角，3 历史匹配。坐标对应缩小的预览，点号不是地图对象 ID |
| sessions/批次ID/revisit.csv | 历史匹配时间、锚点名及通过几何筛选的对应数。本地 .anchors 缓存不导出 |
| sessions/批次ID/references/index.json | JPEG 原片时间近似值、画幅、画质、位置精度、候选集合、人工状态和修订记录。角度为度，时间为毫秒 |
| sessions/批次ID/references/ref_*.jpg | 可选，原片最近解码帧，经 JPEG 保存。待审和排除图片仍在导出中。未选图片时不附 JPEG，但结构化索引仍可能含位置 |

每次仅导出当前道路的原片和传感器数据。另选「附带同项目其他道路」时，把其他道路的 references 目录放进相应道路和批次路径。结构化数据包含项目级底图和汇总信息。电脑工作台按 state 等于 confirmed 筛选，不会把 pending 或 rejected 图当成确认观测。详细操作见[实拍工作台](STUDIO.md)。
