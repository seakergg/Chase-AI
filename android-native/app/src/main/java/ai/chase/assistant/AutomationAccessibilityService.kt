package ai.chase.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * User-enabled, foreground-only screen bridge for CHASE's bounded Python automation API.
 * Password/credential fields are never read or populated by this service.
 */
class AutomationAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: AutomationAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val explicitlyEnabled = getSharedPreferences("chase-screen-automation", MODE_PRIVATE)
            .getBoolean("enabled", false)
        if (!explicitlyEnabled) {
            // Accessibility services must remain opt-in inside CHASE as well as in Android Settings.
            disableSelf()
            return
        }
        instance = this
        serviceInfo = serviceInfo.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 150
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun visibleScreenText(): String {
        val root = rootInActiveWindow ?: return ""
        val output = StringBuilder()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18 || output.length >= 8000) return
            // Never inspect or return password/credential input values.
            if (node.isPassword) return
            val label = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                .joinToString(" ").replace(Regex("\\s+"), " ").trim()
            if (label.isNotBlank()) { val bounds = Rect().also(node::getBoundsInScreen); output.append(label.take(200)); if (node.isClickable) output.append(" [tap:").append(bounds.centerX()).append(",").append(bounds.centerY()).append("]"); output.append('\n') }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(root, 0)
        return output.toString().take(8000)
    }

    fun tap(x: Int, y: Int): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = findClickable(root, x, y, 0) ?: return false
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findClickable(node: AccessibilityNodeInfo?, x: Int, y: Int, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 18 || node.isPassword) return null
        val bounds = Rect().also(node::getBoundsInScreen)
        if (!bounds.contains(x, y)) return null
        for (i in node.childCount - 1 downTo 0) {
            findClickable(node.getChild(i), x, y, depth + 1)?.let { return it }
        }
        return if (node.isClickable) node else null
    }

    fun typeText(value: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (focus.isPassword || !focus.isEditable) return false
        val hint = listOfNotNull(focus.hintText?.toString(), focus.contentDescription?.toString()).joinToString(" ").lowercase()
        if (listOf("password", "passcode", "jelszó", "otp", "verification code", "recovery code", "cvv", "cvc", "bankkártya").any { hint.contains(it) }) return false
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value.take(2000))
        }
        return focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
}
