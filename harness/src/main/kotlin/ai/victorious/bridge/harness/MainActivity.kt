package ai.victorious.bridge.harness

import ai.victorious.bridge.core.BackendRequirement
import ai.victorious.bridge.core.BridgeIdentity
import ai.victorious.bridge.core.BridgeResult
import ai.victorious.bridge.core.Capability
import ai.victorious.bridge.core.Operation
import ai.victorious.bridge.sdk.BridgeCall
import ai.victorious.bridge.sdk.BridgeInfo
import ai.victorious.bridge.sdk.VictoriousBridge
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Victorious Framework on-device harness for the ShizukuV controlled API (docs/DEVICE-TEST-PLAN.md, section 9).
 *
 * It reports exactly what the service says and decides nothing itself: request access, call any operation with
 * hand-typed arguments, repeat concurrently, cancel, and read the full result. It never retries and never
 * hides an error. Everything blocking runs off the main thread, as the SDK requires.
 */
// The project UI is English only by design; this test tool builds its text in code.
@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val inFlight = ConcurrentHashMap<String, BridgeCall>()
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private lateinit var status: TextView
    private lateinit var log: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var roots: EditText
    private lateinit var args: EditText
    private lateinit var count: EditText
    private lateinit var presetSpinner: Spinner
    private lateinit var opSpinner: Spinner
    private lateinit var backendSpinner: Spinner
    private val capabilityBoxes = LinkedHashMap<Capability, CheckBox>()
    private var selectedExpect: String = ""

    private val binderReceived = Shizuku.OnBinderReceivedListener { runOnUiThread { append("binder received"); refreshStatus() } }
    private val binderDead = Shizuku.OnBinderDeadListener { runOnUiThread { append("binder died"); refreshStatus() } }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { code, grantResult ->
        runOnUiThread { append("permission result code=$code grantResult=$grantResult"); refreshStatus() }
    }

    private val ops = Operation.values().toList()
    private val backends = BackendRequirement.values().toList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
        refreshStatus()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        io.shutdown()
        super.onDestroy()
    }

    // ---- actions -------------------------------------------------------------------------------

    private fun refreshStatus() {
        io.execute {
            val text = try {
                if (!VictoriousBridge.isServiceAvailable()) {
                    "Service not reachable (no Binder). Start ShizukuV, then reopen this app.\nA grant is not needed to see this line."
                } else {
                    VictoriousBridge.negotiate()?.let { describe(it) }
                        ?: "Service answered but negotiate() returned nothing (it may not speak this contract)."
                }
            } catch (t: Throwable) {
                "status failed: ${t.javaClass.simpleName}: ${t.message}"
            }
            runOnUiThread { status.text = text }
        }
    }

    private fun describe(i: BridgeInfo): String = buildString {
        append("contract ${i.bridgeApiVersion} (SDK expects ${BridgeIdentity.BRIDGE_API_VERSION}, compatible=${VictoriousBridge.isCompatible(i)})\n")
        append("server version ${i.serverVersion}, running as ${i.execMode ?: "unknown"}, service backend policy ${i.servicePolicy.id}\n")
        append("access: ${i.accessLevel}, grant mode: ${i.grantMode ?: "none"}")
        i.grantRemainingMs?.let { append(", remaining ${it / 1000}s") }
        append("\nheld: ${i.heldCapabilities.map { it.id }.sorted().ifEmpty { listOf("(none)") }.joinToString(", ")}")
        append("\nfile roots: ${i.fileRoots.ifEmpty { listOf("(none)") }.joinToString(", ")}")
        append("\noperations supported: ${i.supportedOperations.size}")
    }

    private fun requestAccess() {
        val caps = capabilityBoxes.filter { it.value.isChecked }.keys.toSet()
        val fileRoots = ArgParser.parseRoots(roots.text.toString())
        if (caps.isEmpty()) { append("request: tick at least one capability"); return }
        io.execute {
            val sent = VictoriousBridge.requestAccess(REQUEST_CODE, caps, fileRoots)
            runOnUiThread {
                append("requestAccess(${caps.map { it.id }.sorted()}, roots=$fileRoots) -> ${if (sent) "sent; answer in ShizukuV" else "NOT sent (service not running?)"}")
            }
        }
    }

    private fun run() {
        val parsed = ArgParser.parse(args.text.toString())
        if (parsed is ArgParser.Result.Error) { append("args: ${parsed.message}"); return }
        val argMap = (parsed as ArgParser.Result.Ok).args
        val n = (count.text.toString().trim().toIntOrNull() ?: 1).coerceIn(1, MAX_REPEAT)
        val op = ops[opSpinner.selectedItemPosition]
        val backend = backends[backendSpinner.selectedItemPosition]
        if (selectedExpect.isNotEmpty()) append("expect: $selectedExpect")
        append("run ${op.id} backend=${backend.id} x$n args=${argMap.keys}")
        repeat(n) { index ->
            val id = UUID.randomUUID().toString()
            val started = System.nanoTime()
            // submit() is non-blocking; the callback arrives on a Binder thread.
            val call = VictoriousBridge.submit(op.id, argMap, backend, requestId = id) { result ->
                inFlight.remove(id)
                val wall = (System.nanoTime() - started) / 1_000_000
                runOnUiThread { append(format(op.id, index, n, result, wall)) }
            }
            inFlight[id] = call
        }
    }

    private fun cancelAll() {
        val calls = inFlight.values.toList()
        append("cancel ${calls.size} in-flight call(s)")
        io.execute { calls.forEach { c -> val ok = c.cancel(); runOnUiThread { append("  cancel ${c.requestId.take(8)} -> $ok") } } }
    }

    private fun format(op: String, index: Int, total: Int, r: BridgeResult, wallMs: Long): String = buildString {
        append("[${index + 1}/$total] $op -> ${r.status}")
        r.errorCode?.let { append(" ${it.name}") }
        r.message?.takeIf { it.isNotBlank() }?.let { append(" \"${it.take(200)}\"") }
        append(" service=${r.durationMs}ms wall=${wallMs}ms mode=${r.execMode ?: "?"} id=${r.requestId.take(8)}")
        if (r.data.isNotEmpty()) append("\n  data: ${summarise(r.data)}")
    }

    private fun summarise(data: Map<String, Any?>): String =
        data.entries.joinToString(", ") { (k, v) ->
            val shown = when (v) {
                is ByteArray -> "<${v.size} bytes: ${String(v, Charsets.UTF_8).take(80).replace('\n', ' ')}>"
                is List<*> -> "[${v.size} items: ${v.take(5).joinToString("|")}]"
                else -> v.toString().take(300)
            }
            "$k=$shown"
        }.take(1500)

    private fun append(line: String) {
        log.append("${clock.format(Date())} $line\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---- UI (framework views only: no AndroidX/Material dependency to go stale) ----------------------

    private fun buildUi(): View {
        val pad = (12 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad); setBackgroundColor(BG) }
        fun label(t: String) = TextView(this).apply { text = t; setTextColor(CYAN); setTypeface(typeface, Typeface.BOLD); setPadding(0, pad, 0, pad / 3) }
        fun mono(t: String = "") = TextView(this).apply { text = t; setTextColor(FG); typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true) }
        fun button(t: String, onClick: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { onClick() } }
        fun edit(hint: String, lines: Int, text: String = "") = EditText(this).apply {
            this.hint = hint; setText(text); setTextColor(FG); setHintTextColor(DIM); typeface = Typeface.MONOSPACE; textSize = 12f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = lines; gravity = android.view.Gravity.TOP
        }
        fun spinner(items: List<String>) = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        }

        root.addView(TextView(this).apply {
            text = "ShizukuV Harness - Victorious Framework\nSDK ${VictoriousBridge.SDK_VERSION}, contract v${BridgeIdentity.BRIDGE_API_VERSION}. A test tool: it shows what the service answers and decides nothing."
            setTextColor(FG)
        })

        root.addView(label("SERVICE"))
        status = mono("checking...")
        root.addView(status)
        root.addView(button("Refresh status") { refreshStatus() })

        root.addView(label("REQUEST ACCESS (scoped capabilities only; legacy full access is not requestable here)"))
        for (c in Capability.scoped) {
            val box = CheckBox(this).apply { text = "${c.id}  [${c.risk}]"; setTextColor(FG) }
            capabilityBoxes[c] = box
            root.addView(box)
        }
        roots = edit("file roots, one per line or comma separated", 2, "/storage/emulated/0/Download")
        root.addView(roots)
        root.addView(button("Request access") { requestAccess() })

        root.addView(label("CALL"))
        presetSpinner = spinner(listOf("(preset: pick a test ID to fill the form)") + Presets.all.map { it.label })
        opSpinner = spinner(ops.map { it.id })
        backendSpinner = spinner(backends.map { it.id })
        root.addView(presetSpinner); root.addView(opSpinner); root.addView(backendSpinner)
        args = edit("key=value per line. #123 integer, ?true boolean, @utf8:text / @hex:0aff / @fill:A:2048 bytes, otherwise a string", 4)
        root.addView(args)
        count = edit("repeat count (concurrent)", 1, "1").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        root.addView(TextView(this).apply { text = "Repeat concurrently (1-$MAX_REPEAT):"; setTextColor(FG) })
        root.addView(count)

        presetSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (position == 0) { selectedExpect = ""; return }
                val preset = Presets.all[position - 1]
                opSpinner.setSelection(ops.indexOf(preset.operation))
                backendSpinner.setSelection(backends.indexOf(preset.backend))
                args.setText(preset.args)
                selectedExpect = preset.expect
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) = Unit
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val weight = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(button("Run") { run() }, weight)
        row.addView(button("Cancel all") { cancelAll() }, weight)
        row.addView(button("Clear log") { log.text = "" }, weight)
        root.addView(row)

        root.addView(label("LOG"))
        log = mono()
        root.addView(log)

        logScroll = ScrollView(this).apply { addView(root); setBackgroundColor(BG) }
        return logScroll
    }

    private companion object {
        const val REQUEST_CODE = 42
        const val MAX_REPEAT = 50
        val BG: Int = Color.parseColor("#0B0F1A")
        val FG: Int = Color.parseColor("#D6E4F0")
        val DIM: Int = Color.parseColor("#6B7A90")
        val CYAN: Int = Color.parseColor("#00E5FF")
    }
}
