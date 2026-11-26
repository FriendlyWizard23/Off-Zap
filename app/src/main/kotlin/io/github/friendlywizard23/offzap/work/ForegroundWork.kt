package io.github.friendlywizard23.offzap.work

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * Long operations (import, export, media check) register here while they run. As long as one
 * is registered, [ArchiveWorkService] runs in the foreground with a progress notification, so
 * Android does not stop the app when the user switches to another one.
 */
class ForegroundWork(private val context: Context) {

    class Task(val id: Long, val title: String, val text: String?, val fraction: Float?)

    /** Reports the progress of one operation; [finish] must be called exactly once. */
    inner class Handle internal constructor(private val id: Long) {
        fun update(text: String?, fraction: Float?) {
            _tasks.update { tasks ->
                tasks.map { if (it.id == id) Task(id, it.title, text, fraction) else it }
            }
        }

        fun finish() {
            _tasks.update { tasks -> tasks.filter { it.id != id } }
        }
    }

    private val ids = AtomicLong()
    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()

    fun begin(title: String): Handle {
        val id = ids.incrementAndGet()
        _tasks.update { it + Task(id, title, null, null) }
        try {
            ContextCompat.startForegroundService(context, Intent(context, ArchiveWorkService::class.java))
        } catch (e: RuntimeException) {
            // Android refuses foreground services for apps in the background (API 31+). The work
            // still runs; it is only more likely to be stopped if the app is left.
        }
        return Handle(id)
    }
}
