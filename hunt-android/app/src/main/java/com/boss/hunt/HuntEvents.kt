package com.boss.hunt

import java.util.concurrent.CopyOnWriteArraySet

object HuntEvents {
    interface Listener {
        fun onHuntMessage(text: String, fromBoss: Boolean, intent: String?, shouldSpeak: Boolean)
        fun onMicStateChanged(enabled: Boolean, status: String)
        fun onAccessibilityStateChanged(enabled: Boolean)
    }

    private val listeners = CopyOnWriteArraySet<Listener>()

    fun register(listener: Listener) {
        listeners.add(listener)
    }

    fun unregister(listener: Listener) {
        listeners.remove(listener)
    }

    fun message(text: String, fromBoss: Boolean = false, intent: String? = null, shouldSpeak: Boolean = false) {
        listeners.forEach { listener ->
            try {
                listener.onHuntMessage(text, fromBoss, intent, shouldSpeak)
            } catch (_: Exception) {
            }
        }
    }

    fun micState(enabled: Boolean, status: String) {
        listeners.forEach { listener ->
            try {
                listener.onMicStateChanged(enabled, status)
            } catch (_: Exception) {
            }
        }
    }

    fun accessibilityState(enabled: Boolean) {
        listeners.forEach { listener ->
            try {
                listener.onAccessibilityStateChanged(enabled)
            } catch (_: Exception) {
            }
        }
    }
}
