package io.github.bytejuno.theta.plugin.hapi

import android.content.Context
import androidx.compose.runtime.*
import io.github.bytejuno.thetacore.sdk.*

internal val LocalHapiHost = compositionLocalOf<RemoteSessionHost?> { null }

internal class NativeHapiSessions(client: HapiClient, context: Context) :
    HapiExternalSessionGroup(client, context), RemoteSessionProvider {
    @Composable
    override fun Present(sessionId: String, host: RemoteSessionHost) {
        CompositionLocalProvider(LocalHapiHost provides host) { SessionDetail(sessionId, host::close) }
    }
}

internal class HapiNativeDraft {
    val text = mutableStateOf("")
    val delivery = mutableStateOf("default")
    val schedule = mutableStateOf<Long?>(null)
}
