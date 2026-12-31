package io.github.bytejuno.theta.plugin.hapi

import android.content.Context
import androidx.compose.runtime.Composable
import io.github.bytejuno.thetacore.sdk.ExternalSessionGroup
import io.github.bytejuno.thetacore.sdk.ExternalSessionItem
import io.github.bytejuno.thetacore.sdk.PluginContext
import io.github.bytejuno.thetacore.sdk.SettingsPage
import io.github.bytejuno.thetacore.sdk.ThetaPlugin

class HapiPlugin : ThetaPlugin {
    private var client: HapiClient? = null

    override suspend fun onEnable(ctx: PluginContext) {
        lateinit var hapiClient: HapiClient
        val configStore = HapiConfigStore(ctx.prefs, ctx.secrets) {
            hapiClient.clearAuthCache()
        }
        hapiClient = HapiClient(configStore)
        client = hapiClient

        createHapiTools(hapiClient).forEach { tool ->
            ctx.register(tool)
        }
        ctx.register(HapiSettingsPage(configStore, hapiClient, ctx.appContext))
        val sessions: ExternalSessionGroup = try {
            NativeHapiSessions(hapiClient, ctx.appContext)
        } catch (_: NoClassDefFoundError) {
            HapiExternalSessionGroup(hapiClient, ctx.appContext)
        }
        ctx.register(sessions)
        ctx.onCleanup {
            hapiClient.clearAuthCache()
        }
    }

    override suspend fun onDisable() {
        client?.clearAuthCache()
        client = null
    }
}

internal class HapiSettingsPage(
    private val configStore: HapiConfigStore,
    private val client: HapiClient,
    private val appContext: Context? = null,
) : SettingsPage {
    override val id = "hapi_settings"
    override val title: String get() = "HAPI"
    override val summary: String get() = HapiL10n.settingsSummary(appContext)

    @Composable
    override fun Content() {
        HapiSettingsScreen(configStore = configStore, client = client)
    }
}

internal open class HapiExternalSessionGroup(
    private val client: HapiClient,
    private val appContext: Context? = null,
) : ExternalSessionGroup {
    override val id = "hapi_sessions"
    override val groupTitle: String get() = "HAPI"

    override suspend fun loadSessions(): List<ExternalSessionItem> {
        val limit = client.sessionDisplayLimit()
        return HapiJsonParser.sortSessionsOfficial(client.listSessions(activeOnly = false, limit = limit)).map { s ->
            val shortPath = s.path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { s.path }
            val prefix = when {
                s.globalPinned -> "★ "
                s.pinned -> "◆ "
                else -> ""
            }
            val subtitle = listOfNotNull(
                s.agent.takeIf { it.isNotBlank() },
                shortPath.takeIf { it.isNotBlank() },
                s.host.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            val badge = HapiL10n.sessionBadge(
                hasPendingPermissions = s.pendingPermissions.isNotEmpty() || s.pendingRequestsCount > 0,
                thinking = s.thinking,
                active = s.active,
                context = appContext,
            )
            ExternalSessionItem(
                id = s.id,
                title = "$prefix${s.name}",
                subtitle = subtitle,
                badge = badge,
                attention = s.pendingPermissions.isNotEmpty() || s.pendingRequestsCount > 0,
                active = s.active || s.thinking,
            )
        }
    }

    @Composable
    override fun SessionDetail(sessionId: String, onBack: () -> Unit) {
        HapiSessionDetailScreen(
            sessionId = sessionId,
            client = client,
            onBack = onBack,
        )
    }
}
