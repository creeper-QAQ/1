package cn.roadlens;

/** Decisions for AR Optional. A visible package is not proof of tracking or depth. */
final class ArCheck {
    enum Step { WAIT, SHOW, REQUEST, VERIFY }
    static final long MAX_WAIT = 8000L, SETTLE = 2300L;
    static boolean supported(String status) {
        return "SUPPORTED_INSTALLED".equals(status) ||
               "SUPPORTED_APK_TOO_OLD".equals(status) ||
               "SUPPORTED_NOT_INSTALLED".equals(status);
    }
    static Step next(String status, boolean disabled, boolean inspectOnly,
                     boolean fromInstaller, long elapsed) {
        if (disabled) return Step.SHOW;
        if ("UNKNOWN_CHECKING".equals(status) && elapsed < MAX_WAIT) return Step.WAIT;
        if (!supported(status) || inspectOnly) return Step.SHOW;
        if (!fromInstaller) return Step.REQUEST;
        if (!"SUPPORTED_INSTALLED".equals(status) && elapsed < SETTLE) return Step.WAIT;
        return Step.VERIFY;
    }
    // If an update is still required after returning from the store, show the
    // actionable requirement and keep the underlying exception in diagnostics.
    static String reason(String availability,String error) {
        if ("SUPPORTED_APK_TOO_OLD".equals(availability)
            && "UnavailableUserDeclinedInstallationException".equals(error))return availability;
        return error;
    }
    static String summary(String status, boolean found) {
        switch (status) {
            case "DISABLED": return "AR 服务已停用";
            case "SUPPORTED_INSTALLED": return "已检测到兼容的 AR 服务";
            case "SUPPORTED_APK_TOO_OLD": return "AR 服务需要更新";
            case "SUPPORTED_NOT_INSTALLED": return found ? "服务已安装，AR 尚未识别" : "尚未检测到 AR 服务";
            case "UNSUPPORTED_DEVICE_NOT_CAPABLE": return "当前系统未通过 AR 兼容检查";
            case "UNKNOWN_CHECKING": case "UNKNOWN_TIMED_OUT": return "AR 服务检查超时";
            case "UnavailableUserDeclinedInstallationException": return found ? "服务已安装，初始化未完成" : "安装或更新未完成";
            case "UnavailableApkTooOldException": return "AR 服务需要更新";
            case "UnavailableSdkTooOldException": return "采集应用的 AR 组件需要更新";
            case "UnavailableDeviceNotCompatibleException": return "当前设备配置未通过兼容检查";
            case "UnavailableArcoreNotInstalledException": return "系统未能连接 AR 服务";
            case "CameraNotAvailableException": return "暂时无法使用相机";
            case "NO_CAMERA": return "请允许沿途使用相机";
            case "NO_DEPTH": return "当前相机不支持深度模式";
            default: return "暂时无法确认 AR 状态";
        }
    }
    static String advice(String status, boolean found) {
        switch (status) {
            case "DISABLED": return "打开服务设置，启用 Google Play Services for AR，再返回检测。";
            case "SUPPORTED_INSTALLED": return "下一步是通过系统配置检查并启动相机。只有开始深度扫描后，才能确认这台手机能否取得深度。";
            case "SUPPORTED_APK_TOO_OLD": case "UnavailableApkTooOldException":
                return "在手机自带软件商店更新 Google Play Services for AR。等更新结束后返回这里。";
            case "SUPPORTED_NOT_INSTALLED": case "UnavailableArcoreNotInstalledException":
                return found ? "确认服务在当前用户下已启用，等待安装完成后重新检测。" :
                    "在手机自带软件商店搜索并安装 Google Play Services for AR。确保和沿途安装在同一用户空间。";
            case "UnavailableUserDeclinedInstallationException":
                return found ? "系统的安装或配置流程已中断。请保持联网，确认商店已完成安装或更新，然后点「重新检测」。如再次弹出系统提示，请按提示完成。" :
                    "系统返回了取消状态。请等待安装或更新完成，再点「重新检测」。";
            case "NO_DEPTH": case "UNSUPPORTED_DEVICE_NOT_CAPABLE": case "UnavailableDeviceNotCompatibleException":
                return "可以用普通取景录制和选图。当前无法生成米制三维网格。";
            case "UnavailableSdkTooOldException": return "请检查沿途的新版本，可先使用普通取景。";
            case "CameraNotAvailableException": return "关闭其他占用相机的应用，回到这里再试。";
            case "NO_CAMERA": return "请返回后再授权相机。";
            default: return "请确认网络可用，等服务准备好再重新检测。检查超时不能说明硬件不支持。";
        }
    }
}
