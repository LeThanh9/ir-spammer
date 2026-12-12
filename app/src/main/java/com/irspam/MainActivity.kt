package com.irspam

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.ConsumerIrManager
import android.os.Bundle
import android.view.Gravity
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
    private lateinit var btnCategory: Button
    private lateinit var btnAll: Button
    private lateinit var btnStop: Button

    private fun nec(addr: Int, cmd: Int): IntArray {
        val list = mutableListOf(9000, 4500)
        val bits = (addr and 0xFF) or ((addr.inv() and 0xFF) shl 8) or
            ((cmd and 0xFF) shl 16) or ((cmd.inv() and 0xFF) shl 24)
        for (i in 0 until 32) {
            list.add(560)
            list.add(if (((bits ushr i) and 1) == 1) 1690 else 560)
        }
        list.add(560)
        return list.toIntArray()
    }

    private fun samsung(addr: Int, cmd: Int): IntArray {
        val list = mutableListOf(4500, 4500)
        val bits = (addr and 0xFF) or ((addr and 0xFF) shl 8) or
            ((cmd and 0xFF) shl 16) or ((cmd.inv() and 0xFF) shl 24)
        for (i in 0 until 32) {
            list.add(560)
            list.add(if (((bits ushr i) and 1) == 1) 1690 else 560)
        }
        list.add(560)
        return list.toIntArray()
    }

    private fun sony(cmd: Int, addr: Int = 1): IntArray {
        val list = mutableListOf(2400, 600)
        val bits = (cmd and 0x7F) or ((addr and 0x1F) shl 7)
        for (i in 0 until 12) {
            list.add(if (((bits ushr i) and 1) == 1) 1200 else 600)
            list.add(600)
        }
        return list.toIntArray()
    }

    private val categories: Map<String, List<IrCode>> by lazy {
        mapOf(
            "TV (Samsung / LG / Sony / Xiaomi)" to listOf(
                IrCode("Samsung Power", 38000, samsung(0x07, 0x02)),
                IrCode("LG Power", 38000, nec(0x04, 0x08)),
                IrCode("Sony Power", 40000, sony(0x15, 0x01)),
                IrCode("Xiaomi / TCL / Hisense", 38000, nec(0x00, 0x0C)),
                IrCode("Toshiba / Sharp", 38000, nec(0x40, 0x12))
            ),
            "Điều hòa (AC)" to listOf(
                IrCode("Midea / Gree Power", 38000, nec(0xB2, 0x7B)),
                IrCode("Panasonic / Daikin", 38000, nec(0x40, 0x04)),
                IrCode("LG AC Power", 38000, nec(0x88, 0x00))
            ),
            "Quạt / Loa / Máy chiếu" to listOf(
                IrCode("Quạt NEC", 38000, nec(0x00, 0x01)),
                IrCode("Loa / Soundbar", 38000, nec(0x00, 0x0A)),
                IrCode("Máy chiếu Epson / BenQ", 38000, nec(0x83, 0x90))
            )
        )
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
            text = "Điều khiển hồng ngoại an toàn • Chống quá tải"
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
            text = "Chưa chạy"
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

        val catNames = categories.keys.toList()
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, catNames)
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
            max = 9 // 100ms .. 1000ms
            progress = 1 // 200ms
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
            setOnClickListener {
                val selected = catNames[spinner.selectedItemPosition]
                startSpam(categories[selected].orEmpty(), selected)
            }
        }

        btnAll = styledButton("Spam hết tất cả", "#7C3AED").apply {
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
                runOnUiThread {
                    stopSpam("Lỗi phần cứng IR: ${e.message}")
                }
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
