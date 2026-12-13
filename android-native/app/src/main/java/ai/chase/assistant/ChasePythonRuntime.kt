package ai.chase.assistant

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ChasePythonRuntime(context: Context) {
    private val appContext = context.applicationContext

    suspend fun run(source: String): String = withContext(Dispatchers.IO) {
        require(source.length <= 24000) { "A Python-feladat túl hosszú (max. 24 000 karakter)." }
        if (!Python.isStarted()) Python.start(AndroidPlatform(appContext))
        val bridge = ScreenBridge()
        val module = Python.getInstance().getModule("chase_runtime")
        module.callAttr("run", source, bridge).toString()
    }

    class ScreenBridge {
        fun screenText(): String = AutomationAccessibilityService.instance?.visibleScreenText()
            ?: throw IllegalStateException("A képernyővezérlő szolgáltatás nincs engedélyezve.")
        fun tap(x: Int, y: Int): Boolean {
            require(x in 0..10000 && y in 0..10000) { "Érvénytelen képernyőkoordináta." }
            return AutomationAccessibilityService.instance?.tap(x, y) ?: false
        }
        fun typeText(value: String): Boolean {
            require(value.length <= 2000)
            return AutomationAccessibilityService.instance?.typeText(value) ?: false
        }
        fun back(): Boolean = AutomationAccessibilityService.instance?.pressBack() ?: false
    }
}
