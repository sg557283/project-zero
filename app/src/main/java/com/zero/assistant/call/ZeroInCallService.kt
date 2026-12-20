package com.zero.assistant.call

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService

class ZeroInCallService : InCallService() {
    override fun onCallAdded(call: Call?) {
        super.onCallAdded(call)
        if (call == null) return
        activeCall = call
        startActivity(
            Intent(this, ZeroInCallActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }

    override fun onCallRemoved(call: Call?) {
        super.onCallRemoved(call)
        if (activeCall === call) activeCall = null
    }

    companion object {
        @Volatile var activeCall: Call? = null
            private set

        fun answer() {
            activeCall?.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY)
        }

        fun disconnect() {
            activeCall?.disconnect()
        }
    }
}
