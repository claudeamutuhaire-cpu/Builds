package com.boss.hunt

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

class HuntAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: HuntAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            serviceInfo = serviceInfo.apply {
                eventTypes = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                notificationTimeout = 100
            }
        } catch (_: Exception) {
        }
        HuntEvents.accessibilityState(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen access is performed only when an explicit action is received.
    }

    override fun onInterrupt() {
    }

    fun goBack(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_BACK)
    } catch (_: Exception) {
        false
    }

    fun showRecents(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_RECENTS)
    } catch (_: Exception) {
        false
    }

    fun showNotifications(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    } catch (_: Exception) {
        false
    }

    fun tapText(target: String): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val wanted = target.trim().lowercase(Locale.ROOT)
            if (wanted.isEmpty()) return false
            val nodes = ArrayList<AccessibilityNodeInfo>()
            collectNodes(root, nodes)
            val matching = nodes.filter { node ->
                node.isVisibleToUser && nodeMatches(node, wanted)
            }
            val direct = matching.firstOrNull { it.isClickable }
            if (direct != null && direct.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            for (node in matching) {
                var parent = node.parent
                var depth = 0
                while (parent != null && depth < 8) {
                    if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                    parent = parent.parent
                    depth++
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun typeText(value: String): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val target = if (focused?.isEditable == true) {
                focused
            } else {
                val nodes = ArrayList<AccessibilityNodeInfo>()
                collectNodes(root, nodes)
                nodes.firstOrNull { it.isVisibleToUser && it.isEditable }
            } ?: return false
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (_: Exception) {
            false
        }
    }

    fun scroll(direction: String): Boolean {
        return try {
            val action = when (direction.lowercase(Locale.ROOT)) {
                "down", "forward" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                "up", "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                else -> return false
            }
            val root = rootInActiveWindow ?: return false
            val nodes = ArrayList<AccessibilityNodeInfo>()
            collectNodes(root, nodes)
            val target = nodes.firstOrNull { it.isVisibleToUser && it.isScrollable } ?: return false
            target.performAction(action)
        } catch (_: Exception) {
            false
        }
    }

    fun readScreen(): String {
        return try {
            val root = rootInActiveWindow ?: return ""
            val nodes = ArrayList<AccessibilityNodeInfo>()
            collectNodes(root, nodes)
            val seen = LinkedHashSet<String>()
            for (node in nodes) {
                if (!node.isVisibleToUser) continue
                val text = node.text?.toString()?.trim().orEmpty()
                val description = node.contentDescription?.toString()?.trim().orEmpty()
                if (text.isNotEmpty()) seen.add(text)
                if (description.isNotEmpty()) seen.add(description)
            }
            seen.joinToString(". ").take(800)
        } catch (_: Exception) {
            ""
        }
    }

    private fun nodeMatches(node: AccessibilityNodeInfo, wanted: String): Boolean {
        val text = node.text?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        return text.lowercase(Locale.ROOT).contains(wanted) ||
            description.lowercase(Locale.ROOT).contains(wanted)
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        output: MutableList<AccessibilityNodeInfo>,
        depth: Int = 0
    ) {
        if (depth > 40 || output.size >= 1_000) return
        output.add(node)
        for (index in 0 until node.childCount) {
            if (output.size >= 1_000) return
            val child = node.getChild(index) ?: continue
            collectNodes(child, output, depth + 1)
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        HuntEvents.accessibilityState(false)
        super.onDestroy()
    }
}
