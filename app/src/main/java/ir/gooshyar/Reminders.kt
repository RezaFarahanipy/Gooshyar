package ir.gooshyar

import android.app.*
import android.content.*
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Gooshyar's own task list, so it can say later what is still open. */
object Tasks {
    private fun file(c: Context) = File(c.filesDir, "tasks.json")
    fun all(c: Context): MutableList<JSONObject> = runCatching {
        val a = JSONArray(file(c).readText()); MutableList(a.length()) { a.getJSONObject(it) }
    }.getOrDefault(mutableListOf())
    fun save(c: Context, list: List<JSONObject>) = file(c).writeText(JSONArray(list).toString())

    private fun pending(c: Context, id: Int) = PendingIntent.getBroadcast(c, id,
        Intent(c, ReminderReceiver::class.java).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(c: Context, task: JSONObject) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val op = pending(c, task.getInt("id"))
        alarms.cancel(op)
        val due = task.optLong("due")
        if (task.optBoolean("done") || due <= System.currentTimeMillis()) return
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, op)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, op)
    }
}

/** Shows a due reminder, and schedules everything again after a restart. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val list = Tasks.all(c)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { list.forEach { Tasks.schedule(c, it) }; return }
        val task = list.firstOrNull { it.getInt("id") == intent.getIntExtra("id", -1) && !it.optBoolean("done") } ?: return
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("remind", "یادآوری", NotificationManager.IMPORTANCE_HIGH))
        val isAlarm = task.optString("kind") == "alarm"
        val notification = Notification.Builder(c, "remind").setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(if (isAlarm) "بیدارباش گوشیار" else "یادآوری گوشیار")
            .setContentText(task.getString("title")).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        if (isAlarm) notification.setCategory(Notification.CATEGORY_ALARM).setPriority(Notification.PRIORITY_MAX)
        manager.notify(task.getInt("id"), notification.build())
        val repeat = task.optLong("repeat")
        if (repeat > 0) {
            task.put("due", task.getLong("due") + repeat)
            Tasks.save(c, list); Tasks.schedule(c, task)
        }
    }
}
