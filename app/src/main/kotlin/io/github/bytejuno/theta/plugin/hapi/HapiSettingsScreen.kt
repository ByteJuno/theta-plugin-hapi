package io.github.bytejuno.theta.plugin.hapi

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bytejuno.thetacore.sdk.ui.ThetaCard
import io.github.bytejuno.thetacore.sdk.ui.ThetaCircularProgress
import io.github.bytejuno.thetacore.sdk.ui.ThetaDivider
import io.github.bytejuno.thetacore.sdk.ui.ThetaPrimaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaSecondaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaSectionTitle
import io.github.bytejuno.thetacore.sdk.ui.ThetaSegmentedTabs
import io.github.bytejuno.thetacore.sdk.ui.ThetaSettingsPage
import io.github.bytejuno.thetacore.sdk.ui.ThetaStatusBadge
import io.github.bytejuno.thetacore.sdk.ui.ThetaSwitchRow
import io.github.bytejuno.thetacore.sdk.ui.ThetaTextField
import io.github.bytejuno.thetacore.sdk.ui.ThetaUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HapiSettingsScreen(
    configStore: HapiConfigStore,
    client: HapiClient,
) {
    val scope = rememberCoroutineScope()
    val tokens = ThetaUi.tokens
    val context = androidx.compose.ui.platform.LocalContext.current
    val appContext = context.applicationContext
    val isZh = HapiL10n.isChineseUi()

    var savedSettings by remember { mutableStateOf(HapiSettings()) }
    var serverUrl by remember { mutableStateOf("") }
    var defaultDir by remember { mutableStateOf("") }
    var autoLogin by remember { mutableStateOf(false) }
    var preferWeb by remember { mutableStateOf(false) }
    var sessionLimit by remember { mutableStateOf(HapiConfigStore.DEFAULT_SESSION_DISPLAY_LIMIT) }
    var sessionLimitInput by remember { mutableStateOf(HapiConfigStore.DEFAULT_SESSION_DISPLAY_LIMIT.toString()) }
    var tokenInput by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }

    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var overview by remember { mutableStateOf<HapiOverview?>(null) }

    fun showStatus(message: String, isError: Boolean = false) {
        statusMessage = message
        statusIsError = isError
    }

    fun refreshOverview(silentIfUnconfigured: Boolean = false, refreshAuth: Boolean = true) {
        scope.launch {
            if (savedSettings.serverUrl.isBlank()) {
                if (!silentIfUnconfigured) showStatus(
                    HapiL10n.tr("请先填写并保存 HAPI 服务地址。", "Please enter and save the HAPI server URL first.", appContext),
                    isError = true,
                )
                return@launch
            }
            busy = true
            try {
                val result = client.testConnection(refreshAuth)
                overview = result
                val online = result.machines.count { it.active }
                val activeSessions = result.sessions.count { it.active }
                val verTag = result.hubVersion.takeIf { it.isNotBlank() }?.let { " · v$it" }.orEmpty()
                showStatus(
                    HapiL10n.tr(
                        "连接正常$verTag · SSE 实时同步 · 在线机器 $online/${result.machines.size} · 活跃会话 $activeSessions/${result.sessions.size}",
                        "Connected$verTag · SSE live · Online machines $online/${result.machines.size} · Active sessions $activeSessions/${result.sessions.size}",
                        appContext,
                    ),
                )
            } catch (error: Exception) {
                showStatus(error.message ?: HapiL10n.tr("连接失败", "Connection failed", appContext), isError = true)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        val (loaded, webPref) = withContext(Dispatchers.IO) {
            runCatching { configStore.load() to configStore.preferWebView() }
                .getOrDefault(HapiSettings() to false)
        }
        savedSettings = loaded
        serverUrl = loaded.serverUrl
        defaultDir = loaded.defaultDirectory
        autoLogin = loaded.autoLogin
        preferWeb = webPref
        sessionLimit = loaded.sessionDisplayLimit
        sessionLimitInput = loaded.sessionDisplayLimit.toString()
        if (loaded.serverUrl.isNotBlank() && (loaded.hasAccessToken || loaded.autoLogin)) {
            refreshOverview(silentIfUnconfigured = true)
        }
    }

    val subtitle = overview?.let { snap ->
        if (isZh) "在线机器 ${snap.machines.count { it.active }}/${snap.machines.size}"
        else "Online machines ${snap.machines.count { it.active }}/${snap.machines.size}"
    } ?: if (savedSettings.serverUrl.isNotBlank()) savedSettings.serverUrl else null

    ThetaSettingsPage(title = "HAPI", subtitle = subtitle) {
        val pairing = remember {
            // Older hosts still provide the manual connection form.
            try { io.github.bytejuno.thetacore.sdk.ui.LocalThetaPairing }
            catch (_: NoClassDefFoundError) { null }
        }?.current
        var manual by remember { mutableStateOf(false) }
        if (pairing != null) {
            ThetaSectionTitle(hapiUiTr("连接 HAPI", "Connect to HAPI"))
            ThetaCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(hapiUiTr("扫描 HAPI Hub 显示的网页码或客户端配对码。", "Scan either QR code shown by HAPI Hub."),
                        style = MaterialTheme.typography.bodySmall, color = tokens.onSurfaceVariant)
                    pairing.Actions(!busy, { input -> parseHapiPairing(input)?.url }) { input ->
                        val pair = parseHapiPairing(input) ?: return@Actions
                        busy = true
                        scope.launch {
                            try {
                                val changed = pair.url != savedSettings.serverUrl
                                showStatus(HapiL10n.tr("正在验证连接…", "Checking connection…", appContext))
                                val updated = client.connectPair(pair, if (changed) "" else defaultDir)
                                savedSettings = updated
                                serverUrl = updated.serverUrl
                                defaultDir = updated.defaultDirectory
                                overview = null
                                autoLogin = false
                                tokenInput = ""
                                tokenVisible = false
                                manual = false
                                showStatus(HapiL10n.tr("正在连接…", "Connecting…", appContext))
                                refreshOverview(refreshAuth = false)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                busy = false
                                showStatus(HapiL10n.tr("配对失败，请检查地址、网络和配对码", "Pairing failed. Check the address, network and code.", appContext), true)
                            }
                        }
                    }
                    statusMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) tokens.error else tokens.primary) }
                    TextButton(onClick = { manual = !manual }, enabled = !busy) {
                        Text(if (manual) hapiUiTr("收起手动配置", "Hide manual setup")
                            else hapiUiTr("手动配置", "Manual setup"))
                    }
                }
            }
        }
        if (pairing == null || manual) {
            // Section 1: Connection
            ThetaSectionTitle(hapiUiTr("连接与鉴权", "Connection & Auth"))
            ThetaCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ThetaTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text(hapiUiTr("HAPI Hub 地址", "HAPI Hub URL")) },
                        placeholder = { Text(hapiUiTr("例如 100.120.32.105:3006 或 https://hapi.example.com", "e.g. 100.120.32.105:3006 or https://hapi.example.com")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    ThetaTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = {
                            Text(
                                if (savedSettings.hasAccessToken) {
                                    hapiUiTr("Access Token（已加密保存，留空不变）", "Access Token (encrypted; leave blank to keep)")
                                } else {
                                    hapiUiTr("Access Token（可选）", "Access Token (optional)")
                                },
                            )
                        },
                        placeholder = { Text("HAPI cliApiToken") },
                        singleLine = true,
                        visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(
                                onClick = { tokenVisible = !tokenVisible },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text(if (tokenVisible) hapiUiTr("隐藏", "Hide") else hapiUiTr("显示", "Show"), style = MaterialTheme.typography.labelMedium)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (savedSettings.hasAccessToken) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = hapiUiTr("令牌已保存在 Theta 加密密钥库", "Token stored in Theta encrypted keystore"),
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.primary,
                            )
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                onClick = {
                                    scope.launch {
                                        val updated = withContext(Dispatchers.IO) {
                                            configStore.save(
                                                serverUrl = serverUrl,
                                                autoLogin = autoLogin,
                                                defaultDirectory = defaultDir,
                                                newAccessToken = null,
                                                clearAccessToken = true,
                                            )
                                        }
                                        savedSettings = updated
                                        tokenInput = ""
                                        showStatus(HapiL10n.tr("已清除保存的 Access Token", "Saved Access Token cleared", appContext))
                                    }
                                },
                            ) {
                                Text(hapiUiTr("清除令牌", "Clear Token"), style = MaterialTheme.typography.labelMedium, color = tokens.error)
                            }
                        }
                    }

                    ThetaTextField(
                        value = defaultDir,
                        onValueChange = { defaultDir = it },
                        label = { Text(hapiUiTr("默认工作目录（可选）", "Default working directory (optional)")) },
                        placeholder = { Text("/home/ubuntu/ai-work") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                ThetaDivider()

                ThetaSwitchRow(
                    title = hapiUiTr("Tailscale 无感登录", "Tailscale seamless login"),
                    subtitle = hapiUiTr("通过可信 Tailscale / 家庭局域网自动换取凭据", "Automatically obtain credentials over trusted Tailscale / LAN"),
                    checked = autoLogin,
                    onCheckedChange = { autoLogin = it },
                )

                ThetaDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThetaPrimaryButton(
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    val updated = withContext(Dispatchers.IO) {
                                        configStore.save(
                                            serverUrl = serverUrl,
                                            autoLogin = autoLogin,
                                            defaultDirectory = defaultDir,
                                            newAccessToken = tokenInput.ifBlank { null },
                                            sessionDisplayLimit = sessionLimitInput.trim().toIntOrNull(),
                                        )
                                    }
                                    savedSettings = updated
                                    serverUrl = updated.serverUrl
                                    defaultDir = updated.defaultDirectory
                                    sessionLimit = updated.sessionDisplayLimit
                                    sessionLimitInput = updated.sessionDisplayLimit.toString()
                                    tokenInput = ""
                                    showStatus(HapiL10n.tr("配置已保存", "Settings saved", appContext))
                                    if (updated.serverUrl.isNotBlank() && (updated.hasAccessToken || updated.autoLogin)) {
                                        refreshOverview(silentIfUnconfigured = true)
                                    }
                                } catch (error: Exception) {
                                    showStatus(error.message ?: HapiL10n.tr("保存失败", "Save failed", appContext), isError = true)
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) {
                        Text(hapiUiTr("保存配置", "Save"))
                    }
                    ThetaSecondaryButton(
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        onClick = { refreshOverview(silentIfUnconfigured = false) },
                    ) {
                        if (busy) {
                            ThetaCircularProgress(size = 15.dp, strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(hapiUiTr("测试连接", "Test"))
                    }
                }
            }

        }

        // Section 2: Display & reading preference
        ThetaSectionTitle(hapiUiTr("会话显示与打开方式", "Session display & view mode"))
        ThetaCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = hapiUiTr("默认视图模式", "Default view mode"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = tokens.onSurface,
                )
                Text(
                    text = if (preferWeb) {
                        hapiUiTr("内嵌完整 HAPI 网页（含终端与文件）", "Embedded full HAPI web UI (terminal & files)")
                    } else {
                        hapiUiTr("Theta 原生风格（秒开、自动轮询、支持一键切网页）", "Theta native style (instant open, auto-polling, one-tap web switch)")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                )
                ThetaSegmentedTabs(
                    labels = listOf(hapiUiTr("原生", "Native"), hapiUiTr("网页", "Web")),
                    selectedIndex = if (preferWeb) 1 else 0,
                    onSelect = { idx ->
                        val isWeb = idx == 1
                        preferWeb = isWeb
                        runCatching { configStore.setPreferWebView(isWeb) }
                    },
                )
            }

            ThetaDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = hapiUiTr("显示会话条数", "Displayed sessions"),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = tokens.onSurface,
                    )
                    ThetaStatusBadge(
                        label = if (isZh) "最多 $sessionLimit 条" else "Up to $sessionLimit",
                        positive = true,
                    )
                }
                Text(
                    text = hapiUiTr(
                        "范围 1–200，作用于 Theta 侧边栏与 HAPI 会话列表",
                        "Range 1–200, applied to Theta sidebar & HAPI session list",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(5, 10, 20, 25, 50, 100, 200).forEach { preset ->
                        val selected = sessionLimit == preset
                        Surface(
                            onClick = {
                                val applied = runCatching { configStore.setSessionDisplayLimit(preset) }
                                    .getOrDefault(HapiConfigStore.clampSessionDisplayLimit(preset))
                                sessionLimit = applied
                                sessionLimitInput = applied.toString()
                                savedSettings = savedSettings.copy(sessionDisplayLimit = applied)
                                showStatus(
                                    HapiL10n.tr(
                                        "已设为最多显示 $applied 条会话",
                                        "Session display limit set to $applied",
                                        appContext,
                                    ),
                                )
                            },
                            shape = CircleShape,
                            color = if (selected) tokens.primaryContainer else tokens.surfaceContainerHigh,
                        ) {
                            Text(
                                text = preset.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) tokens.onPrimaryContainer else tokens.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ThetaTextField(
                        value = sessionLimitInput,
                        onValueChange = { raw ->
                            sessionLimitInput = raw.filter(Char::isDigit).take(3)
                        },
                        label = { Text(hapiUiTr("自定义条数 (1–200)", "Custom limit (1–200)")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    ThetaSecondaryButton(
                        enabled = !busy && sessionLimitInput.toIntOrNull() != null,
                        onClick = {
                            val parsed = sessionLimitInput.toIntOrNull() ?: return@ThetaSecondaryButton
                            val applied = runCatching { configStore.setSessionDisplayLimit(parsed) }
                                .getOrDefault(HapiConfigStore.clampSessionDisplayLimit(parsed))
                            sessionLimit = applied
                            sessionLimitInput = applied.toString()
                            savedSettings = savedSettings.copy(sessionDisplayLimit = applied)
                            showStatus(
                                HapiL10n.tr(
                                    "已设为最多显示 $applied 条会话",
                                    "Session display limit set to $applied",
                                    appContext,
                                ),
                            )
                        },
                    ) {
                        Text(hapiUiTr("应用", "Apply"))
                    }
                }
            }
        }

        if (pairing == null) statusMessage?.let { msg ->
            Surface(
                color = if (statusIsError) tokens.errorContainer else tokens.primaryContainer.copy(alpha = 0.72f),
                shape = tokens.cardShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    color = if (statusIsError) tokens.onErrorContainer else tokens.onPrimaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        // Section 3: Live Machines & Sessions overview
        overview?.let { snap ->
            ThetaSectionTitle(
                if (isZh) "在线 Runner 机器 (${snap.machines.count { it.active }}/${snap.machines.size})"
                else "Online runner machines (${snap.machines.count { it.active }}/${snap.machines.size})",
            )
            ThetaCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (snap.machines.isEmpty()) {
                        Text(hapiUiTr("暂无已注册机器", "No registered machines"), style = MaterialTheme.typography.bodySmall, color = tokens.onSurfaceVariant)
                    } else {
                        snap.machines.forEachIndexed { idx, m ->
                            if (idx > 0) ThetaDivider(insetStart = 0.dp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (m.active) Color(0xFF2E9E5B) else tokens.outline),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = m.host,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (m.platform.isNotBlank()) {
                                        Text(
                                            text = m.platform,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.onSurfaceVariant,
                                        )
                                    }
                                }
                                ThetaStatusBadge(
                                    label = if (m.active) hapiUiTr("在线", "Online") else hapiUiTr("离线", "Offline"),
                                    positive = m.active,
                                )
                            }
                        }
                    }
                }
            }

            ThetaSectionTitle(hapiUiTr("已注册 AI 工具 (9)", "Registered AI tools (9)"))
            ThetaCard {
                Text(
                    text = "hapi_list_machines · hapi_list_sessions · hapi_read_session · hapi_create_session · hapi_send_message · hapi_respond_permission · hapi_abort_session · hapi_git_diff · hapi_manage_session",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}
