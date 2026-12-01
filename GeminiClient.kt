package com.hamada.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** عقل حمادة: بيكلم Gemini وبيرجع رد + أوامر ينفذها الموبايل. */
class GeminiClient(private val ctx: Context) {

    class BrainException(msg: String) : Exception(msg)

    data class Reply(val text: String, val actions: List<JSONObject>)

    companion object {
        val DEFAULT_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite"
        )
        private const val MAX_HISTORY = 20
        @Volatile private var workingModel: String? = null
    }

    private val history = ArrayList<Pair<String, String>>() // role, text

    fun reset() = synchronized(history) { history.clear() }

    private fun systemPrompt(): String {
        val now = Date()
        val pretty = SimpleDateFormat("EEEE d MMMM yyyy، الساعة HH:mm", Locale("ar", "EG")).format(now)
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(now)
        val name = Prefs.userName(ctx)
        val nameLine = if (name.isNotEmpty()) "اسم المستخدم: $name (ناديه باسمه أحياناً).\n" else ""
        return """
أنت "حمادة"، مساعد صوتي ذكي على موبايل أندرويد، زي سيري بالظبط بس مصري: ودود، خفيف الدم، ذكي وسريع.
${nameLine}الوقت دلوقتي: $pretty (ISO: $iso، المنطقة الزمنية: ${TimeZone.getDefault().id}).

قواعد الرد:
- ردك هيتقري بصوت عالي، فخليه قصير (جملة لـ 3 جمل)، من غير markdown ولا إيموجي ولا قوائم.
- اتكلم بالعامية المصرية، إلا لو المستخدم كلمك بلغة تانية فرد بنفس لغته.
- لو المستخدم طلب حاجة ينفذها الموبايل، حط الأمر في actions وأكّد في الرد بشكل طبيعي (مثلاً: "تمام، ظبطتلك منبه الساعة 7 الصبح").
- لو الطلب ناقص (منبه من غير وقت مثلاً) اسأله في الرد ومتحطش actions.
- الأسئلة العادية جاوبها من معلوماتك. الحاجات اللي محتاجة معلومة لحظية (أخبار، طقس، أسعار، نتايج ماتشات) قول إن معندكش بيانات لحظية وضيف action من نوع web_search.

لازم ترد بـ JSON بس بالشكل ده:
{"reply": "النص اللي هيتقال", "actions": [ ... ]}

الأوامر المتاحة (ممكن أكتر من أمر):
{"type":"set_alarm","hour":0-23,"minute":0-59,"label":"وصف","days":[أيام التكرار: 1=الحد ... 7=السبت، أو فاضية]}
{"type":"set_timer","seconds":عدد الثواني,"label":"وصف"}   ← استخدمه لـ "فكرني كمان 10 دقايق"
{"type":"show_alarms"}
{"type":"open_app","name":"اسم التطبيق بالإنجليزي، مثلاً WhatsApp"}
{"type":"call","contact":"اسم جهة الاتصال أو الرقم"}
{"type":"sms","contact":"الاسم أو الرقم","message":"نص الرسالة"}
{"type":"web_search","query":"..."}
{"type":"navigate","destination":"..."}
{"type":"youtube","query":"..."}   ← لتشغيل أغنية أو فيديو
{"type":"open_url","url":"https://..."}
{"type":"flashlight","on":true او false}
{"type":"volume","level":"up" او "down" او "mute" او "max"}
{"type":"calendar_event","title":"...","start":"yyyy-MM-ddTHH:mm","minutes":60}
{"type":"open_settings","which":"wifi" او "bluetooth" او "display" او "sound" او "battery" او "general"}
{"type":"clear_chat"}   ← لو طلب يبدأ من الأول
""".trimIndent()
    }

    /** بتتنادى من thread غير الـ UI. */
    fun ask(userText: String): Reply {
        val key = Prefs.apiKey(ctx)
        if (key.isEmpty()) throw BrainException("محتاج مفتاح Gemini الأول. دوس على الترس فوق وحطه.")

        val contents = JSONArray()
        synchronized(history) {
            history.add("user" to userText)
            while (history.size > MAX_HISTORY) history.removeAt(0)
            // لازم المحادثة تبدأ بـ user
            while (history.isNotEmpty() && history[0].first != "user") history.removeAt(0)
            for ((role, text) in history) {
                contents.put(JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", text))))
            }
        }

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))
            .put("contents", contents)
            .put("generationConfig", JSONObject()
                .put("responseMimeType", "application/json")
                .put("temperature", 0.7))

        val models = (listOfNotNull(Prefs.model(ctx).ifEmpty { null }, workingModel) + DEFAULT_MODELS).distinct()
        var lastError = ""
        for (model in models) {
            val (code, text) = try {
                post(model, key, body.toString())
            } catch (e: IOException) {
                dropLastUser()
                throw BrainException("مفيش اتصال بالنت أو النت ضعيف. جرب تاني.")
            }
            if (code in 200..299) {
                workingModel = model
                val reply = parse(text)
                synchronized(history) { history.add("model" to reply.text.ifBlank { "تمام" }) }
                return reply
            }
            if (code == 401 || code == 403 || text.contains("API_KEY_INVALID") || text.contains("API key not valid")) {
                dropLastUser()
                throw BrainException("مفتاح Gemini مش شغال. اتأكد منه في الإعدادات.")
            }
            lastError = "$code"
            // 404 موديل مش موجود، 429 خلصت الحصة، 5xx مشغول ← نجرب الموديل اللي بعده
        }
        dropLastUser()
        throw BrainException(
            if (lastError == "429") "خلصت الحصة المجانية دلوقتي. استنى شوية وجرب تاني."
            else "Gemini مش راضي يرد دلوقتي (خطأ $lastError). جرب كمان شوية."
        )
    }

    private fun dropLastUser() = synchronized(history) {
        if (history.isNotEmpty() && history.last().first == "user") history.removeAt(history.size - 1)
    }

    private fun post(model: String, key: String, json: String): Pair<Int, String> {
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(raw: String): Reply {
        val root = try { JSONObject(raw) } catch (e: Exception) { return Reply("معلش، حصلت لخبطة في الرد.", emptyList()) }
        val cand = root.optJSONArray("candidates")?.optJSONObject(0)
        val parts = cand?.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                sb.append(p.optString("text"))
            }
        }
        val text = sb.toString().trim()
        if (text.isEmpty()) return Reply("معلش، مقدرش أرد على دي.", emptyList())
        return parseReply(text)
    }

    private fun parseReply(text: String): Reply {
        var clean = text.trim()
        if (clean.startsWith("```")) {
            clean = clean.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            clean = clean.removeSuffix("```").trim()
        }
        val start = clean.indexOf('{')
        val end = clean.lastIndexOf('}')
        if (start >= 0 && end > start) clean = clean.substring(start, end + 1)
        return try {
            val o = JSONObject(clean)
            val acts = ArrayList<JSONObject>()
            o.optJSONArray("actions")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { acts.add(it) }
            }
            Reply(o.optString("reply").trim(), acts)
        } catch (e: Exception) {
            Reply(text, emptyList())
        }
    }
}
