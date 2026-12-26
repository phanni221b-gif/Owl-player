package `is`.xyz.mpv

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** Keep just a dirty bit when stopped. Never start inventory work behind the video. */
internal class VideoChanges(private val activity: AppCompatActivity, private val refresh: () -> Boolean) :
    DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())
    private var visible = false
    private var dirty = false
    private var registered = false
    private val update = Runnable {
        if (visible && dirty && !OwlSession.ending && !activity.isFinishing && !activity.isDestroyed)
            dirty = !refresh()
    }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            dirty = true
            schedule()
        }
    }
    fun schedule() {
        handler.removeCallbacks(update)
        if (visible && dirty) handler.postDelayed(update, 650)
    }
    init { activity.lifecycle.addObserver(this) }
    override fun onStart(owner: LifecycleOwner) {
        visible = true
        if (!registered) {
            try {
                activity.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
                registered = true
            } catch (_: SecurityException) { /* Access can be granted on a later entry. */ }
        }
        schedule()
    }
    override fun onStop(owner: LifecycleOwner) {
        visible = false
        handler.removeCallbacks(update)
    }
    override fun onDestroy(owner: LifecycleOwner) {
        visible = false
        handler.removeCallbacksAndMessages(null)
        if (registered) activity.contentResolver.unregisterContentObserver(observer)
        registered = false
    }
}
