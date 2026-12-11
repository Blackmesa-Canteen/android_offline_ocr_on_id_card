package io.github.blackmesacanteen.idcardocr

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.blackmesacanteen.idcardocr.ui.IdCardOcrApp
import io.github.blackmesacanteen.idcardocr.ui.theme.IdCardOcrTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Every screen can show personal data: the preview shows the card, the result its
        // fields. FLAG_SECURE blocks screenshots and screen recording, and keeps the system from
        // saving a recents thumbnail of the window to disk.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            IdCardOcrTheme {
                IdCardOcrApp()
            }
        }
    }
}
