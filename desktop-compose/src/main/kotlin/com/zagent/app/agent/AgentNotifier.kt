package com.zagent.app.agent

import android.content.Context
import android.content.Intent

/**
 * Notifications Android → desktop : no-op (l'app desktop vit au premier plan,
 * la fenêtre est la « notification » ; ZEphemeral gère les messages in-app).
 * API et constantes conservées pour ne pas modifier les appelants.
 */
object AgentNotifier {
    const val EXTRA_CONVERSATION = "conv_id"
    const val CH_RUN = "agent_run"
    const val CH_ALERT = "agent_alert"

    @Volatile var appInForeground: Boolean = true

    fun ensureChannels(ctx: Context) {}
    fun runningNotification(ctx: Context, text: String): android.app.Notification = android.app.Notification()
    fun alert(ctx: Context, title: String, text: String, conversationId: String? = null) {}
}
