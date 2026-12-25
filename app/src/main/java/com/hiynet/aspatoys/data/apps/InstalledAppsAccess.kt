package com.hiynet.aspatoys.data.apps

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * 读取手机已安装应用列表的权限检测与引导。
 *
 * 标准 Android 11+ 上声明 `QUERY_ALL_PACKAGES` 即可读取；但国产定制 ROM（MIUI / HyperOS /
 * ColorOS / OriginOS / HarmonyOS / MagicOS 等，遵循 T/TAF 108-2022 规范）会额外校验运行时权限
 * [PermissionGetInstalledApps] 或定制 AppOps，未授权时 `PackageManager.getInstalledPackages`
 * 会静默返回空列表（或仅本应用）。
 */
object InstalledAppsAccess {
    /** 国内厂商通用的「读取已安装应用列表」运行时权限（T/TAF 108-2022）。 */
    const val PermissionGetInstalledApps = "com.android.permission.GET_INSTALLED_APPS"

    /** MIUI / HyperOS 私有 AppOp 编号（OP_GET_INSTALLED_APPS）。 */
    private const val MiuiOpGetInstalledApps = 10022

    /** 正常设备至少有几十个系统/用户包；过滤掉本应用后仅剩 ≤2 个时基本可判定被系统限制读取。 */
    private const val MinUnrestrictedInstalledCount = 3

    enum class Status {
        /** 无需额外运行时授权或已授予。 */
        GRANTED,

        /** 系统支持标准运行时权限弹窗，尚未授权，可直接主动申请。 */
        NEEDS_RUNTIME_REQUEST,

        /** 系统未开放标准运行时弹窗但拦截了应用列表（或已被永久拒绝），需跳系统权限设置页。 */
        NEEDS_SETTINGS,
    }

    /** 当前系统是否定义了 [PermissionGetInstalledApps] 作为可弹窗申请的运行时（dangerous）权限。 */
    fun supportsRuntimePermission(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPermissionInfo(PermissionGetInstalledApps, 0)
        info.protection == PermissionInfo.PROTECTION_DANGEROUS
    }.getOrDefault(false)

    /** 检查当前应用列表读取权限状态。 */
    fun inspect(context: Context): Status {
        if (supportsRuntimePermission(context)) {
            val granted = ContextCompat.checkSelfPermission(context, PermissionGetInstalledApps) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return Status.NEEDS_RUNTIME_REQUEST
        }
        val miuiOpMode = checkMiuiAppOp(context)
        if (miuiOpMode != null && miuiOpMode != AppOpsManager.MODE_ALLOWED) {
            return Status.NEEDS_SETTINGS
        }
        return Status.GRANTED
    }

    /** 首次安装引导进入时是否应当主动拉起系统权限申请弹窗。 */
    fun needsRuntimeRequest(context: Context): Boolean = inspect(context) == Status.NEEDS_RUNTIME_REQUEST

    /** 即使系统未暴露权限检查接口，若枚举结果几乎为空（仅本应用或极少数白名单包），也判定为被系统拦截。 */
    fun isListLikelyRestricted(apps: List<TargetApp>): Boolean =
        isInstalledCountRestricted(apps.count { it.installed })

    internal fun isInstalledCountRestricted(otherInstalledCount: Int): Boolean =
        otherInstalledCount < MinUnrestrictedInstalledCount

    /** 判断系统是否还能再次弹出运行时授权对话框（用于区分「拒绝过但可重弹」与「不再询问」）。 */
    fun shouldShowRationale(context: Context): Boolean {
        val activity = context.findActivity() ?: return false
        return runCatching {
            ActivityCompat.shouldShowRequestPermissionRationale(activity, PermissionGetInstalledApps)
        }.getOrDefault(false)
    }

    /**
     * 打开当前应用的权限管理页（小米系优先直达 MIUI/HyperOS 权限页，其余或失败时回退到系统应用详情页）。
     */
    fun openPermissionSettings(context: Context): Boolean {
        if (isXiaomiFamily()) {
            val miui = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(miui) }.isSuccess) return true
        }
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(details) }.isSuccess
    }

    private fun checkMiuiAppOp(context: Context): Int? {
        if (!isXiaomiFamily()) return null
        return runCatching {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return null
            val method = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            method.invoke(ops, MiuiOpGetInstalledApps, Process.myUid(), context.packageName) as? Int
        }.getOrNull()
    }

    private fun isXiaomiFamily(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val brand = Build.BRAND.orEmpty()
        return manufacturer.equals("xiaomi", ignoreCase = true) ||
            brand.equals("xiaomi", ignoreCase = true) ||
            brand.equals("redmi", ignoreCase = true) ||
            brand.equals("poco", ignoreCase = true)
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
