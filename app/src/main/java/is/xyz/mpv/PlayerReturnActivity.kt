package `is`.xyz.mpv

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Invisible target of the background-playback notification. An externally opened player lives in
 * the calling app's task, which a plain activity intent cannot reach, so its task is brought to the
 * front instead. Otherwise this behaves like the old notification intent.
 */
class PlayerReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val external = MPVActivity.liveExternalPlayer()
        if (external != null) {
            val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.moveTaskToFront(external.taskId, 0)
        } else {
            startActivity(Intent(this, MPVActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        finish()
    }
}
