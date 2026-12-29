package ar.conquista.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    private val vm: GameModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { val c = LocalContext.current.applicationContext; val geo = remember { Geo(c) }; AppRoot(vm, geo) }
    }
    override fun onWindowFocusChanged(f: Boolean) {
        super.onWindowFocusChanged(f)
        if (f) androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
    override fun onStop() { super.onStop(); vm.save() }
}
