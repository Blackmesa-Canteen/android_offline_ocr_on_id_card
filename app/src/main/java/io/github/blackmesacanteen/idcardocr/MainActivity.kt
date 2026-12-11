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
        // 每个界面都可能显示个人数据：预览界面显示卡片，结果界面显示其字段。FLAG_SECURE 会阻止截屏
        // 和录屏，并防止系统把窗口的最近任务缩略图保存到磁盘。
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            IdCardOcrTheme {
                IdCardOcrApp()
            }
        }
    }
}
