package com.irspam

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.ConsumerIrManager
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

data class IrCode(val name: String, val freq: Int, val pattern: IntArray)

class MainActivity : AppCompatActivity() {

    private lateinit var irManager: ConsumerIrManager
    private val running = AtomicBoolean(false)
    @Volatile private var delayMs = 200L

    private lateinit var statusBadge: TextView
    private lateinit var counterText: TextView
    private lateinit var currentCodeText: TextView
    private lateinit var delayLabel: TextView
    private lateinit var spinner: Spinner
    private lateinit var btnCategory: Button
    private lateinit var btnAll: Button
    private lateinit var btnStop: Button

    private var categories: Map<String, List<IrCode>> = emptyMap()
    private var catNames: List<String> = emptyList()

    private fun parseHexBytes(hex: String): IntArray =
        hex.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.mapNotNull {
            it.toIntOrNull(16)
        }.toIntArray()

    private fun nec(addr: Int, cmd: Int, ext: Boolean = false): IntArray {
        val list = mutableListOf(9000, 4500)
        val a0 = addr and 0xFF
        val a1 = if (ext) (addr ushr 8) and 0xFF else a0.inv() and 0xFF
        val c0 = cmd and 0xFF
        val c1 = c0.inv() and 0xFF
        val bits = a0 or (a1 shl 8) or (c0 shl 16) or (c1 shl 24)
        for (i in 0 until 32) {
            list.add(560)
            list.add(if (((bits ushr i) and 1) == 1) 1690 else 560)
        }
        list.add(560)
        return list.toIntArray()
    }

    private fun samsung32(addr: Int, cmd: Int): IntArray {
        val list = mutableListOf(4500, 4500)
        val a0 = addr and 0xFF
        val c0 = cmd and 0xFF
        val bits = a0 or (a0 shl 8) or (c0 shl 16) or ((c0.inv() and 0xFF) shl 24)
        for (i in 0 until 32) {
            list.add(560)
            list.add(if (((bits ushr i) and 1) == 1) 1690 else 560)
        }
        list.add(560)
        return list.toIntArray()
    }

    private fun sony(cmd: Int, addr: Int, bitsCount: Int = 12): IntArray {
        val list = mutableListOf(2400, 600)
        val bits = (cmd and 0x7F) or ((addr and 0xFF) shl 7)
        for (i in 0 until bitsCount) {
            list.add(if (((bits ushr i) and 1) == 1) 1200 else 600)
            list.add(600)
        }
        return list.toIntArray()
    }

    private fun encodeParsed(proto: String, addrHex: String, cmdHex: String): Pair<Int, IntArray>? {
        val a = parseHexBytes(addrHex)
        val c = parseHexBytes(cmdHex)
        if (a.isEmpty() || c.isEmpty()) return null
        val addr = a[0] or ((a.getOrElse(1) { 0 }) shl 8)
        val cmd = c[0]
        return when {
            proto.equals("Samsung32", true) -> 38000 to samsung32(addr, cmd)
            proto.startsWith("SIRC", true) -> {
                val bits = if (proto.contains("15")) 15 else if (proto.contains("20")) 20 else 12
                40000 to sony(cmd, addr, bits)
            }
            proto.equals("NECext", true) -> 38000 to nec(addr, cmd, ext = true)
            else -> 38000 to nec(addr, cmd, ext = false)
        }
    }

    private fun loadIrDb() {
        thread(name = "IrDbLoader") {
            val map = linkedMapOf<String, MutableList<IrCode>>()
            runCatching {
                assets.open("irdb_power.txt").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val p = line.split('|')
                        if (p.size < 6) return@forEach
                        val cat = p[0]
                        val dev = p[1].substringAfterLast('/')
                        val btn = p[2]
                        val type = p[3]
                        val code: IrCode? = if (type == "raw") {
                            val freq = p[4].toIntOrNull() ?: 38000
                            val pat = p[5].trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.filter { it > 0 }.toIntArray()
                            if (pat.isNotEmpty() && freq > 0) IrCode("$dev ($btn)", freq, pat) else null
                        } else if (type == "parsed" && p.size >= 7) {
                            encodeParsed(p[4], p[5], p[6])?.let { (freq, pat) ->
                                IrCode("$dev ($btn)", freq, pat)
                            }
                        } else null
                        if (code != null) {
                            map.getOrPut(cat) { mutableListOf() }.add(code)
                        }
                    }
                }
            }
            val sorted = map.entries.sortedByDescending { it.value.size }.associate { it.key to it.value }
            val names = sorted.entries.map { "${it.key} (${it.value.size})" }
            runOnUiThread {
                categories = sorted
                catNames = sorted.keys.toList()
                spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
                val total = sorted.values.sumOf { it.size }
                currentCodeText.text = "Đã nạp $total mã từ Flipper-IRDB (${sorted.size} danh mục)"
                btnCategory.isEnabled = total > 0
                btnAll.isEnabled = total > 0
            }
        }
    }

    private fun cardBg(colorHex: String, radiusDp: Float = 16f): GradientDrawable {
        val density = resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = radiusDp * density
        }
    }

    private fun styledButton(label: String, bgHex: String): Button {
        val d = resources.displayMetrics.density
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            background = cardBg(bgHex, 14f)
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        irManager = getSystemService(Context.CONSUMER_IR_SERVICE) as ConsumerIrManager
        val d = resources.displayMetrics.density
        val hasIr = irManager.hasIrEmitter()

        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0F172A"))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (36 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
        }

        val title = TextView(this).apply {
            text = "IR Spammer Pro"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(this).apply {
            text = "Flipper-IRDB • Chống quá tải phần cứng"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(0, (4 * d).toInt(), 0, (20 * d).toInt())
        }

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg("#1E293B", 18f)
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }

        statusBadge = TextView(this).apply {
            text = if (hasIr) "● SẴN SÀNG (IR BLASTER OK)" else "● KHÔNG CÓ MẮT HỒNG NGOẠI"
            setTextColor(Color.parseColor(if (hasIr) "#22C55E" else "#EF4444"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }

        counterText = TextView(this).apply {
            text = "0"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, (8 * d).toInt(), 0, (2 * d).toInt())
        }

        currentCodeText = TextView(this).apply {
            text = "Đang nạp kho mã Flipper-IRDB..."
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 14f
        }

        statusCard.addView(statusBadge)
        statusCard.addView(counterText)
        statusCard.addView(currentCodeText)

        val controlCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg("#1E293B", 18f)
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }

        spinner = Spinner(this).apply {
            background = cardBg("#334155", 12f)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }

        delayLabel = TextView(this).apply {
            text = "Độ trễ an toàn: 200 ms"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13f
        }

        val seekBar = SeekBar(this).apply {
            max = 9
            progress = 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    delayMs = ((p + 1) * 100).toLong()
                    delayLabel.text = "Độ trễ an toàn: $delayMs ms"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        controlCard.addView(spinner)
        controlCard.addView(delayLabel)
        controlCard.addView(seekBar)

        btnCategory = styledButton("Spam theo danh mục", "#0284C7").apply {
            isEnabled = false
            setOnClickListener {
                val idx = spinner.selectedItemPosition
                if (idx in catNames.indices) {
                    val key = catNames[idx]
                    startSpam(categories[key].orEmpty(), key)
                }
            }
        }

        btnAll = styledButton("Spam hết tất cả", "#7C3AED").apply {
            isEnabled = false
            setOnClickListener {
                startSpam(categories.values.flatten(), "Tất cả")
            }
        }

        btnStop = styledButton("Dừng ngay", "#DC2626").apply {
            isEnabled = false
            alpha = 0.5f
            setOnClickListener { stopSpam("Đã dừng") }
        }

        container.addView(title)
        container.addView(subtitle)
        container.addView(statusCard)
        container.addView(controlCard)
        container.addView(btnCategory)
        container.addView(btnAll)
        container.addView(btnStop)

        root.addView(container)
        setContentView(root)
        loadIrDb()
    }

    private fun setRunningUi(active: Boolean) {
        btnCategory.isEnabled = !active
        btnAll.isEnabled = !active
        btnCategory.alpha = if (active) 0.5f else 1f
        btnAll.alpha = if (active) 0.5f else 1f
        btnStop.isEnabled = active
        btnStop.alpha = if (active) 1f else 0.5f
    }

    private fun startSpam(codes: List<IrCode>, label: String) {
        if (!irManager.hasIrEmitter()) {
            currentCodeText.text = "Lỗi: Thiết bị không có phần cứng IR!"
            return
        }
        if (codes.isEmpty() || !running.compareAndSet(false, true)) return

        setRunningUi(true)
        statusBadge.text = "● ĐANG PHÁT ($label)"
        statusBadge.setTextColor(Color.parseColor("#38BDF8"))

        thread(name = "IrSpamWorker") {
            var count = 0
            try {
                while (running.get()) {
                    for (code in codes) {
                        if (!running.get()) break
                        irManager.transmit(code.freq, code.pattern)
                        count++
                        val c = count
                        runOnUiThread {
                            counterText.text = c.toString()
                            currentCodeText.text = "Đang gửi: ${code.name}"
                        }
                        Thread.sleep(delayMs)
                    }
                }
            } catch (e: InterruptedException) {
                // Normal stop
            } catch (e: Exception) {
                runOnUiThread { stopSpam("Lỗi phần cứng IR: ${e.message}") }
            }
        }
    }

    private fun stopSpam(reason: String) {
        running.set(false)
        setRunningUi(false)
        statusBadge.text = "● ĐÃ DỪNG"
        statusBadge.setTextColor(Color.parseColor("#F59E0B"))
        currentCodeText.text = reason
    }

    override fun onPause() {
        super.onPause()
        if (running.get()) stopSpam("Tự dừng khi ẩn app (chống quá tải)")
    }

    override fun onDestroy() {
        running.set(false)
        super.onDestroy()
    }
}
