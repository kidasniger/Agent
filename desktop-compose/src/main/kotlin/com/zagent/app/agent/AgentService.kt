package com.zagent.app.agent

import android.content.Context
import com.zagent.app.R

/**
 * Service au premier plan Android → desktop : no-op (l'app tourne dans la
 * fenêtre ; le verrou empêche la mise en sommeil de l'agent). API conservée.
 */
class AgentService : android.content.Activity() {
    companion object {
        @Volatile var devServerActive = false

        fun start(ctx: Context, text: String = ctx.getString(R.string.notif_agent_travaille)) {
            devServerActive = true
        }

        fun stop(ctx: Context) {
            devServerActive = false
        }
    }
}
