package com.hamada.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : Activity(), SpeechHelper.Callback {

    companion object {
        const val EXTRA_LISTEN = "com.hamada.assistant.LISTEN"
        private const val REQ_BASIC = 1
        private const val IDLE_HINT = "دوس على الكرة أو المايك وكلمني"
    }

    private lateinit var orb: OrbView
    private lateinit var status: TextView
    private lateinit var partial: TextView
    private lateinit var chatList: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var mic: ImageButton

    private lateinit var speaker: Speaker
    private lateinit var speech: SpeechHelper
    private lateinit var brain: GeminiClient
    private lateinit var executor: ActionExecutor

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var busy = false
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        orb = findViewById(R.id.orb)
        status = findViewById(R.id.status)
        partial = findViewById(R.id.partial)
        chatList = findViewById(R.id.chatList)
        chatScroll = findViewById(R.id.chatScroll)
        input = findViewById(R.id.input)
        mic = findViewById(R.id.btnMic)

        speaker = Speaker(this)
        speech = SpeechHelper(this, this)
        brain = GeminiClient(this)
        executor = ActionExecutor(this)

        mic.setOnClickListener { toggleListen() }
        orb.setOnClickListener { toggleListen() }
        findViewById<ImageButton>(R.id.btnSend).setOnClickListener { sendTyped() }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) { sendTyped(); true } else false
        }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        val name = Prefs.userName(this)
        addBubble(if (name.isNotEmpty()) "أهلاً يا $name! أنا حمادة. أقدر أظبطلك منبه، أجاوب أي سؤال، أفتح تطبيق، أكلم حد... قول بس." else
            "أهلاً! أنا حمادة. أقدر أظبطلك منبه، أجاوب أي سؤال، أفتح تطبيق، أكلم حد... قول بس.", false)
        if (Prefs.apiKey(this).isEmpty()) {
            addBubble("عشان أشتغل محتاج مفتاح Gemini مجاني. دوس على الترس فوق وحطه.", false)
        }
        setState(OrbView.State.IDLE, IDLE_HINT)

        askBasicPermissions()
        startBackgroundIfAllowed()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val wantsListen = i.action == Intent.ACTION_ASSIST ||
            i.action == Intent.ACTION_VOICE_COMMAND ||
            i.getBooleanExtra(EXTRA_LISTEN, false)
        if (wantsListen) {
            i.removeExtra(EXTRA_LISTEN)
            i.action = Intent.ACTION_MAIN
            main.postDelayed({ if (!destroyed && !busy) startListening() }, 350)
        }
    }

    private fun askBasicPermissions() {
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_BASIC)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BASIC) startBackgroundIfAllowed()
    }

    private fun startBackgroundIfAllowed() {
        if (Prefs.background(this) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            HamadaService.start(this)
        }
    }

    override fun onStart() {
        super.onStart()
        HamadaService.setPaused(true)
    }

    // ---------- الصوت ----------

    private fun toggleListen() {
        if (speech.isListening) speech.stop() else startListening()
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_BASIC)
            return
        }
        if (busy) return
        speaker.stop()
        partial.text = ""
        setState(OrbView.State.LISTENING, "سامعك...")
        speech.start()
    }

    override fun onListening() {
        setState(OrbView.State.LISTENING, "سامعك...")
    }

    override fun onLevel(level: Float) {
        orb.level = level
    }

    override fun onPartial(text: String) {
        partial.text = text
    }

    override fun onResult(text: String) {
        partial.text = ""
        orb.level = 0f
        handleText(text)
    }

    override fun onSpeechError(msg: String) {
        partial.text = ""
        orb.level = 0f
        setState(OrbView.State.IDLE, msg)
    }

    // ---------- الكتابة ----------

    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)
        if (speech.isListening) speech.cancel()
        handleText(t)
    }

    // ---------- العقل ----------

    private fun handleText(text: String) {
        if (busy) return
        busy = true
        speaker.stop()
        addBubble(text, true)
        setState(OrbView.State.THINKING, "بيفكر...")
        worker.execute {
            var reply: GeminiClient.Reply? = null
            var error: String? = null
            try {
                reply = brain.ask(text)
            } catch (e: GeminiClient.BrainException) {
                error = e.message
            } catch (e: Exception) {
                error = "حصلت مشكلة: ${e.message}"
            }
            main.post {
                if (destroyed) return@post
                busy = false
                val r = reply
                if (r != null) onReply(r) else {
                    val m = error ?: "حصلت مشكلة."
                    addBubble(m, false)
                    speakOut(m)
                }
            }
        }
    }

    private fun onReply(r: GeminiClient.Reply) {
        val problems = ArrayList<String>()
        val later = ArrayList<JSONObject>()
        for (a in r.actions) {
            when {
                a.optString("type") == "clear_chat" -> { brain.reset(); chatList.removeAllViews() }
                executor.isLaunching(a) -> later.add(a)
                else -> executor.run(a)?.let { problems.add(it) }
            }
        }
        val text = (listOf(r.text) + problems).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { "تمام." }
        addBubble(text, false)
        val asksBack = later.isEmpty() && problems.isEmpty() && r.actions.isEmpty() &&
            (r.text.trim().endsWith("؟") || r.text.trim().endsWith("?"))
        speakOut(text) {
            for (a in later) executor.run(a)?.let { m -> addBubble(m, false); speakOut(m) }
            if (asksBack && !destroyed && hasWindowFocus()) startListening()
        }
    }

    private fun speakOut(text: String, done: () -> Unit = {}) {
        if (!Prefs.speak(this) || text.isBlank()) {
            setState(OrbView.State.IDLE, IDLE_HINT)
            done()
            return
        }
        setState(OrbView.State.SPEAKING, "بيتكلم...")
        speaker.speak(text, Prefs.speechRate(this)) {
            if (destroyed) return@speak
            if (orb.state == OrbView.State.SPEAKING) setState(OrbView.State.IDLE, IDLE_HINT)
            done()
        }
    }

    // ---------- الواجهة ----------

    private fun setState(s: OrbView.State, msg: String) {
        orb.state = s
        status.text = msg
        mic.isSelected = s == OrbView.State.LISTENING
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addBubble(text: String, user: Boolean) {
        val tv = TextView(this).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 16f
            setLineSpacing(0f, 1.2f)
            setBackgroundResource(if (user) R.drawable.bubble_user else R.drawable.bubble_bot)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setTextIsSelectable(true)
            alpha = 0f
            translationY = dp(12).toFloat()
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = if (user) Gravity.END else Gravity.START
            topMargin = dp(8)
        }
        chatList.addView(tv, lp)
        while (chatList.childCount > 80) chatList.removeViewAt(0)
        tv.animate().alpha(1f).translationY(0f).setDuration(250).start()
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    override fun onStop() {
        super.onStop()
        HamadaService.setPaused(false)
        if (speech.isListening) speech.cancel()
    }

    override fun onDestroy() {
        destroyed = true
        worker.shutdownNow()
        speech.destroy()
        speaker.shutdown()
        super.onDestroy()
    }
}
