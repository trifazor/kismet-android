package app.kismet

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.ui.CaptureViewModel
import app.kismet.ui.CapturePanel
import app.kismet.ui.KismetTheme
import kotlinx.coroutines.launch

/** The quick panel for typing or speaking. It opens over any app. */
class CaptureActivity : ComponentActivity() {
    private val vm by viewModels<CaptureViewModel>()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) read(intent)
        setContent {
            KismetTheme {
                val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                val scope = rememberCoroutineScope()
                val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { finish() } }
                app.kismet.ui.MicGate(vm)
                ModalBottomSheet({ finish() }, sheetState = sheet) {
                    val projects by kismet.repo.projects.collectAsStateWithLifecycle(emptyList())
                    androidx.compose.runtime.CompositionLocalProvider(app.kismet.ui.LocalProjects provides projects.associateBy { it.id }) { CapturePanel(vm, close, onOpenSettings = { startActivity(MainActivity.intent(this@CaptureActivity, "settings")); finish() }, onOpenItem = { startActivity(MainActivity.intent(this@CaptureActivity, "today", it)); finish() }) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    override fun onStop() {
        super.onStop()
        // Never keep the microphone open in the background.
        if (!isChangingConfigurations) vm.stopListening()
    }

    private fun read(intent: Intent) {
        val shared = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString() ?: intent.getStringExtra(Intent.EXTRA_TEXT)
        vm.start(
            shared?.take(2000)?.replace(Regex("\\s+"), " ")?.trim().orEmpty(), intent.getLongExtra("day", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.let { app.kismet.ui.Place(java.time.LocalDate.ofEpochDay(it)) },
            voice = intent.getBooleanExtra("voice", false) || intent.action == Intent.ACTION_ASSIST,
        )
    }

    companion object {
        fun intent(context: Context, voice: Boolean = false, day: Long? = null): Intent =
            Intent(context, CaptureActivity::class.java).setAction(if (voice) "app.kismet.SPEAK" else "app.kismet.ADD").putExtra("voice", voice)
                .apply { if (day != null) putExtra("day", day) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
