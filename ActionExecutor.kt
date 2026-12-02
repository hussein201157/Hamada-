package com.hamada.assistant

import android.Manifest
import android.app.Activity
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/** بينفذ الأوامر اللي Gemini بيطلبها. بيرجع رسالة لو حصلت مشكلة، أو null لو تمام. */
class ActionExecutor(private val ctx: Context) {

    companion object {
        const val REQ_CONTACTS = 42
        private val LAUNCHING = setOf(
            "show_alarms", "open_app", "call", "sms", "web_search", "navigate",
            "youtube", "open_url", "calendar_event", "open_settings"
        )
        private val APP_ALIASES = mapOf(
            "whatsapp" to "com.whatsapp", "واتساب" to "com.whatsapp", "واتس" to "com.whatsapp",
            "facebook" to "com.facebook.katana", "فيسبوك" to "com.facebook.katana", "فيس" to "com.facebook.katana",
            "messenger" to "com.facebook.orca", "ماسنجر" to "com.facebook.orca",
            "instagram" to "com.instagram.android", "انستجرام" to "com.instagram.android", "انستا" to "com.instagram.android",
            "youtube" to "com.google.android.youtube", "يوتيوب" to "com.google.android.youtube",
            "tiktok" to "com.zhiliaoapp.musically", "تيكتوك" to "com.zhiliaoapp.musically",
            "telegram" to "org.telegram.messenger", "تليجرام" to "org.telegram.messenger",
            "chrome" to "com.android.chrome", "كروم" to "com.android.chrome",
            "maps" to "com.google.android.apps.maps", "googlemaps" to "com.google.android.apps.maps", "خرائط" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm", "جيميل" to "com.google.android.gm",
            "spotify" to "com.spotify.music", "سبوتيفاي" to "com.spotify.music",
            "snapchat" to "com.snapchat.android", "سناب" to "com.snapchat.android",
            "x" to "com.twitter.android", "twitter" to "com.twitter.android", "تويتر" to "com.twitter.android",
            "playstore" to "com.android.vending", "googleplay" to "com.android.vending",
            "uber" to "com.ubercab", "اوبر" to "com.ubercab",
            "netflix" to "com.netflix.mediaclient", "نتفليكس" to "com.netflix.mediaclient"
        )
    }

    fun isLaunching(a: JSONObject) = a.optString("type") in LAUNCHING

    fun run(a: JSONObject): String? = try {
        when (a.optString("type")) {
            "set_alarm" -> setAlarm(a)
            "set_timer" -> setTimer(a)
            "show_alarms" -> start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            "open_app" -> openApp(a.optString("name"))
            "call" -> call(a.optString("contact"))
            "sms" -> sms(a.optString("contact"), a.optString("message"))
            "web_search" -> webSearch(a.optString("query"))
            "navigate" -> navigate(a.optString("destination"))
            "youtube" -> start(view("https://www.youtube.com/results?search_query=" + Uri.encode(a.optString("query"))))
            "open_url" -> start(view(a.optString("url")))
            "flashlight" -> flashlight(a.optBoolean("on", true))
            "volume" -> volume(a.optString("level"))
            "calendar_event" -> calendar(a)
            "open_settings" -> openSettings(a.optString("which"))
            else -> null
        }
    } catch (e: ActivityNotFoundException) {
        "مفيش تطبيق على الموبايل يعمل الحاجة دي."
    } catch (e: SecurityException) {
        "محتاج إذن عشان أعمل كده."
    } catch (e: Exception) {
        "حصلت مشكلة وأنا بنفذ الأمر."
    }

    private fun start(i: Intent): String? {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return null
    }

    private fun view(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))

    private fun setAlarm(a: JSONObject): String? {
        val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hour", 7).coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minute", 0).coerceIn(0, 59))
            val label = a.optString("label")
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            a.optJSONArray("days")?.let { arr ->
                val days = ArrayList<Int>()
                for (k in 0 until arr.length()) {
                    val d = arr.optInt(k, 0)
                    if (d in 1..7) days.add(d)
                }
                if (days.isNotEmpty()) putExtra(AlarmClock.EXTRA_DAYS, days)
            }
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        return start(i)
    }

    private fun setTimer(a: JSONObject): String? {
        val secs = a.optInt("seconds", 60).coerceIn(1, 86400)
        val i = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, secs)
            val label = a.optString("label")
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        return start(i)
    }

    private fun norm(s: String) = s.lowercase(Locale.ROOT)
        .replace(" ", "").replace("-", "").replace("_", "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        .replace('ة', 'ه').replace('ى', 'ي')

    private fun openApp(name: String): String? {
        val n = norm(name)
        if (n.isEmpty()) return "قولي اسم التطبيق."
        val pm = ctx.packageManager
        if (n in setOf("camera", "كاميرا", "الكاميرا")) return start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        if (n in setOf("settings", "اعدادات", "الاعدادات")) return start(Intent(Settings.ACTION_SETTINGS))
        APP_ALIASES[n]?.let { pkg -> pm.getLaunchIntentForPackage(pkg)?.let { return start(it) } }

        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val labeled = apps.map { it to norm(it.loadLabel(pm).toString()) }
        val best = labeled.firstOrNull { it.second == n }
            ?: labeled.firstOrNull { it.second.startsWith(n) }
            ?: labeled.firstOrNull { it.second.contains(n) || (it.second.length >= 3 && n.contains(it.second)) }
        best?.let { (info, _) ->
            pm.getLaunchIntentForPackage(info.activityInfo.packageName)?.let { return start(it) }
        }
        return "ملقتش تطبيق اسمه $name على الموبايل."
    }

    private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** بيرجع رقم أو رسالة خطأ. */
    private fun resolveNumber(contact: String): Pair<String?, String?> {
        val c = contact.trim()
        if (c.isEmpty()) return null to "تحب تكلم مين؟"
        val digits = c.filter { it.isDigit() || it == '+' }
        if (digits.length >= 3 && digits.length >= c.replace(" ", "").length - 1) return digits to null
        if (!granted(Manifest.permission.READ_CONTACTS)) {
            val a = ctx as? Activity
            if (a != null) {
                a.requestPermissions(
                    arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), REQ_CONTACTS
                )
            }
            return null to "اديني إذن جهات الاتصال من جوه تطبيق حمادة وقولها تاني."
        }
        val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(c))
        ctx.contentResolver.query(
            uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null
        )?.use { cur ->
            if (cur.moveToFirst()) {
                val num = cur.getString(0)
                if (!num.isNullOrBlank()) return num to null
            }
        }
        return null to "ملقتش $c في جهات الاتصال."
    }

    private fun call(contact: String): String? {
        val (num, err) = resolveNumber(contact)
        if (num == null) return err
        val action = if (granted(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return start(Intent(action, Uri.parse("tel:" + Uri.encode(num))))
    }

    private fun sms(contact: String, message: String): String? {
        val (num, err) = resolveNumber(contact)
        if (num == null) return err
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(num)))
        i.putExtra("sms_body", message)
        return start(i)
    }

    private fun webSearch(q: String): String? {
        return try {
            start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q))
        } catch (e: ActivityNotFoundException) {
            start(view("https://www.google.com/search?q=" + Uri.encode(q)))
        }
    }

    private fun navigate(dest: String): String? {
        return try {
            start(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest))))
        } catch (e: ActivityNotFoundException) {
            start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dest))))
        }
    }

    private fun flashlight(on: Boolean): String? {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "الموبايل ده مفيهوش فلاش."
        cm.setTorchMode(id, on)
        return null
    }

    private fun volume(level: String): String? {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = AudioManager.STREAM_MUSIC
        when (level) {
            "up" -> repeat(3) { am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
            "down" -> repeat(3) { am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }
            "mute" -> am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            "max" -> am.setStreamVolume(s, am.getStreamMaxVolume(s), AudioManager.FLAG_SHOW_UI)
        }
        return null
    }

    private fun calendar(a: JSONObject): String? {
        val parsed: Long? = try {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).parse(a.optString("start"))?.time
        } catch (e: Exception) { null }
        val begin = parsed ?: System.currentTimeMillis()
        val mins = a.optInt("minutes", 60).coerceAtLeast(5)
        val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, a.optString("title"))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + mins * 60_000L)
        return start(i)
    }

    private fun openSettings(which: String): String? {
        val action = when (which) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            else -> Settings.ACTION_SETTINGS
        }
        return start(Intent(action))
    }
}
