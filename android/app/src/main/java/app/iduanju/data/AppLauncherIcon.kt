package app.iduanju.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.iduanju.R

/**
 * Fork 专属桌面启动图标三选一。
 *
 * 三款都通过 [android.content.pm.PackageManager] 的 activity-alias 切换：
 * [app.iduanju.MainActivity] 本身保留下来承接 App 内显式 Intent（音乐/小说/TV 模式回跳），
 * 桌面 MAIN/LAUNCHER 入口改由三个别名分别承担，同一时刻只启用一个。
 * 默认启用青绿层叠；蓝紫玻璃层、珊瑚桃层叠为备选。
 */
enum class AppLauncherIcon(
    val storedKey: String,
    val label: String,
    /** activity-alias 组件全名（与 AndroidManifest 中的别名一一对应）。 */
    val aliasClassName: String,
    /** App 内选择界面预览图（drawable-nodpi，不走自适应图标裁剪）。 */
    @DrawableRes val previewRes: Int,
    /** 安装时清单默认启用状态；只有默认款为 true。 */
    val manifestDefault: Boolean,
) {
    TEAL(
        storedKey = "teal",
        label = "青绿层叠",
        aliasClassName = "app.iduanju.MainActivityIconTeal",
        previewRes = R.drawable.app_icon_teal_preview,
        manifestDefault = true,
    ),
    VIOLET(
        storedKey = "violet",
        label = "蓝紫玻璃层",
        aliasClassName = "app.iduanju.MainActivityIconViolet",
        previewRes = R.drawable.app_icon_violet_preview,
        manifestDefault = false,
    ),
    CORAL(
        storedKey = "coral",
        label = "珊瑚桃层叠",
        aliasClassName = "app.iduanju.MainActivityIconCoral",
        previewRes = R.drawable.app_icon_coral_preview,
        manifestDefault = false,
    );

    companion object {
        val DEFAULT: AppLauncherIcon = TEAL

        fun fromStored(value: String?): AppLauncherIcon =
            entries.firstOrNull { it.storedKey == value } ?: DEFAULT
    }
}

/** 桌面图标选择的持久化与启动器别名启用状态管理。 */
object AppIconPref {
    private const val PREFS = "idj"
    private const val KEY = "ui.appIcon"

    private val prefs by lazy {
        runCatching {
            app.iduanju.IdjApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }.getOrNull()
    }

    var selected: AppLauncherIcon by mutableStateOf(
        AppLauncherIcon.fromStored(prefs?.getString(KEY, null)),
    )
        private set

    /**
     * 启动时把已保存的选择同步到启动器别名状态。
     *
     * 全新安装时清单已按默认款启用、不用再动组件状态；只有与保存选择不一致时才切换，
     * 避免每次冷启动都发出组件启停广播导致桌面图标闪烁。
     */
    fun applyStoredOnStartup(ctx: Context) {
        apply(ctx, selected, onlyIfNeeded = true)
    }

    /** 保存新选择并立即切换桌面图标；返回启动器别名状态是否切换成功。 */
    fun select(ctx: Context, variant: AppLauncherIcon): Boolean {
        selected = variant
        prefs?.edit()?.putString(KEY, variant.storedKey)?.apply()
        return apply(ctx, variant, onlyIfNeeded = false)
    }

    private fun component(ctx: Context, variant: AppLauncherIcon): ComponentName =
        ComponentName(ctx.packageName, variant.aliasClassName)

    private fun apply(ctx: Context, target: AppLauncherIcon, onlyIfNeeded: Boolean): Boolean =
        runCatching {
            val pm = ctx.packageManager
            fun effectiveEnabled(variant: AppLauncherIcon): Boolean = when (
                pm.getComponentEnabledSetting(component(ctx, variant))
            ) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                else -> variant.manifestDefault
            }
            if (onlyIfNeeded && AppLauncherIcon.entries.all { effectiveEnabled(it) == (it == target) }) {
                return@runCatching true
            }
            // 先启用目标别名再停用其余别名，保证任一时刻至少有一个桌面入口；
            // DONT_KILL_APP 避免切换图标时把当前进程杀掉。
            pm.setComponentEnabledSetting(
                component(ctx, target),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            AppLauncherIcon.entries.filter { it != target }.forEach { other ->
                pm.setComponentEnabledSetting(
                    component(ctx, other),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            true
        }.getOrDefault(false)
}
