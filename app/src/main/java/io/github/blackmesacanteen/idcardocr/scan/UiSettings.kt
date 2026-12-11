package io.github.blackmesacanteen.idcardocr.scan

import android.content.Context
import android.content.SharedPreferences

/**
 * The app's only stored data: UI settings, currently whether the debug overlay is on. Kept in a
 * private [SharedPreferences] file; never holds a frame, recognised text or a field. Backups are
 * off (`allowBackup="false"`), so it stays on the device.
 *
 * 应用唯一存储的数据：界面设置，目前只有调试信息浮层是否打开。保存在私有的 [SharedPreferences] 文件
 * 中；从不保存帧、识别出的文本或字段。备份已关闭（`allowBackup="false"`），因此只留在本机。
 */
internal class UiSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /**
     * Whether the debug overlay is shown on the scan screen; off by default.
     *
     * 扫描界面是否显示调试信息浮层；默认关闭。
     */
    var debugOverlay: Boolean
        get() = prefs.getBoolean(KEY_DEBUG_OVERLAY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DEBUG_OVERLAY, value).apply()
        }

    private companion object {
        const val FILE_NAME = "ui_settings"
        const val KEY_DEBUG_OVERLAY = "debug_overlay"
    }
}
