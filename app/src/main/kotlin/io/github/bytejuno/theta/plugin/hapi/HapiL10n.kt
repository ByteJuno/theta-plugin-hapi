package io.github.bytejuno.theta.plugin.hapi

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

internal object HapiL10n {
    fun resolveLocale(context: Context? = null): Locale {
        if (context != null) {
            val appLocales = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.getSystemService(LocaleManager::class.java)?.applicationLocales
                } else {
                    null
                }
            }.getOrNull()
            if (appLocales != null && !appLocales.isEmpty) {
                appLocales[0]?.let { return it }
            }
            val cfgLocales = runCatching { context.resources?.configuration?.locales }.getOrNull()
            if (cfgLocales != null && !cfgLocales.isEmpty) {
                cfgLocales[0]?.let { return it }
            }
        }
        return Locale.getDefault()
    }

    fun isChinese(locale: Locale = Locale.getDefault()): Boolean =
        locale.language.equals("zh", ignoreCase = true)

    fun isChinese(context: Context?): Boolean = isChinese(resolveLocale(context))

    fun tr(zh: String, en: String, context: Context? = null): String =
        if (isChinese(context)) zh else en

    @Composable
    fun isChineseUi(): Boolean {
        val config = LocalConfiguration.current
        val context = LocalContext.current
        val appLocales = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.getSystemService(LocaleManager::class.java)?.applicationLocales
            } else {
                null
            }
        }.getOrNull()
        val locale = when {
            appLocales != null && !appLocales.isEmpty -> appLocales[0] ?: Locale.getDefault()
            !config.locales.isEmpty -> config.locales[0] ?: Locale.getDefault()
            else -> Locale.getDefault()
        }
        return isChinese(locale)
    }

    fun settingsSummary(context: Context? = null): String = tr(
        zh = "连接远程 HAPI Hub · 管理开发会话与工具审批",
        en = "Connect remote HAPI Hub · Manage dev sessions & tool approvals",
        context = context,
    )

    fun sessionBadge(
        hasPendingPermissions: Boolean,
        thinking: Boolean,
        active: Boolean,
        context: Context? = null,
    ): String = when {
        hasPendingPermissions -> tr("待审批", "Approval", context)
        thinking -> tr("思考中", "Thinking", context)
        active -> tr("运行中", "Active", context)
        else -> tr("空闲", "Idle", context)
    }
}

@Composable
internal fun hapiUiTr(zh: String, en: String): String =
    if (HapiL10n.isChineseUi()) zh else en
