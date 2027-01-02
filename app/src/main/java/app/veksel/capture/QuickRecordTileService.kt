package app.veksel.capture

import app.veksel.tr

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import app.veksel.R
import app.veksel.ui.QuickRecordActivity

/**
 * 系统控制中心「记一笔」快捷磁贴：
 * 支付宝/微信前台扫码没弹通知时，下拉控制中心点一下，直接在当前界面上方弹出半屏速记卡片。
 */
class QuickRecordTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, QuickRecordActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                REQ_OPEN_QUICK,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val REQ_OPEN_QUICK = 3201

        /** Android 13+ 一键请求系统弹窗将「记一笔」磁贴加入控制中心 */
        fun requestAddTile(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val sbm = context.getSystemService(StatusBarManager::class.java) ?: return
            sbm.requestAddTileService(
                ComponentName(context, QuickRecordTileService::class.java),
                context.getString(R.string.quick_tile_label),
                Icon.createWithResource(context, R.drawable.ic_stat_veksel),
                context.mainExecutor,
            ) { result ->
                val msg = when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> tr("已将「记一笔」添加到控制中心", "Record tile added to Quick Settings")
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> tr("「记一笔」已经在控制中心里了", "The Record tile is already in Quick Settings")
                    else -> null
                }
                if (msg != null) Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
