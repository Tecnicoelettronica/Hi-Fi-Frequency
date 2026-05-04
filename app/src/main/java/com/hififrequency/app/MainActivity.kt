package com.hififrequency.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.util.Locale
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var editSingleFreq: EditText
    private lateinit var editMinFreq: EditText
    private lateinit var editMaxFreq: EditText
    private lateinit var editSweepSeconds: EditText
    private lateinit var seekFrequency: SeekBar
    private lateinit var textSliderFreq: TextView
    private lateinit var textCurrentFrequency: TextView
    private lateinit var textStatus: TextView
    private lateinit var textModeHint: TextView
    private lateinit var textSweepInfo: TextView
    private lateinit var buttonFixFrequency: MaterialButton
    private lateinit var buttonPlayMain: MaterialButton
    private lateinit var buttonModeSingle: MaterialButton
    private lateinit var buttonModeSweep: MaterialButton
    private lateinit var settingsPanel: View
    private lateinit var panelSingleSettings: View
    private lateinit var panelSweepSettings: View

    private val toneEngine = ToneEngine()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val sweepHandler = Handler(Looper.getMainLooper())

    private var mode: Mode = Mode.IDLE
    private var selectedMode: SelectedMode = SelectedMode.SINGLE
    private var isFixed = false
    private var sweepMin = 200.0
    private var sweepMax = 2000.0
    private var sweepSeconds = 10.0
    private var sweepStartTime = 0L
    private var fixedProgress = 0.0
    private var suppressSliderCallback = false

    private enum class Mode { IDLE, SINGLE, SWEEP }
    private enum class SelectedMode { SINGLE, SWEEP }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        editSingleFreq = findViewById(R.id.editSingleFreq)
        editMinFreq = findViewById(R.id.editMinFreq)
        editMaxFreq = findViewById(R.id.editMaxFreq)
        editSweepSeconds = findViewById(R.id.editSweepSeconds)
        seekFrequency = findViewById(R.id.seekFrequency)
        textSliderFreq = findViewById(R.id.textSliderFreq)
        textCurrentFrequency = findViewById(R.id.textCurrentFrequency)
        textStatus = findViewById(R.id.textStatus)
        textModeHint = findViewById(R.id.textModeHint)
        textSweepInfo = findViewById(R.id.textSweepInfo)
        buttonFixFrequency = findViewById(R.id.buttonFixFrequency)
        buttonPlayMain = findViewById(R.id.buttonPlayMain)
        buttonModeSingle = findViewById(R.id.buttonModeSingle)
        buttonModeSweep = findViewById(R.id.buttonModeSweep)
        settingsPanel = findViewById(R.id.settingsPanel)
        panelSingleSettings = findViewById(R.id.panelSingleSettings)
        panelSweepSettings = findViewById(R.id.panelSweepSettings)

        findViewById<MaterialButton>(R.id.buttonMinus).setOnClickListener { nudgeFrequency(-0.1) }
        findViewById<MaterialButton>(R.id.buttonPlus).setOnClickListener { nudgeFrequency(0.1) }
        findViewById<MaterialButton>(R.id.buttonApplySingle).setOnClickListener {
            applySingleFrequency()
            closeSettingsPanel()
        }
        findViewById<MaterialButton>(R.id.buttonPlaySweep).setOnClickListener {
            validateSweepInputs()
            closeSettingsPanel()
        }
        findViewById<MaterialButton>(R.id.buttonMenu).setOnClickListener { toggleSettingsPanel() }
        findViewById<MaterialButton>(R.id.buttonStop).setOnClickListener { stopAll() }
        buttonPlayMain.setOnClickListener {
            if (selectedMode == SelectedMode.SINGLE) playSingle() else playSweep()
        }
        buttonFixFrequency.setOnClickListener { toggleFixFrequency() }
        buttonModeSingle.setOnClickListener { switchSelectedMode(SelectedMode.SINGLE) }
        buttonModeSweep.setOnClickListener { switchSelectedMode(SelectedMode.SWEEP) }

        editSingleFreq.setText("1000.0")
        editMinFreq.setText("200.0")
        editMaxFreq.setText("2000.0")
        editSweepSeconds.setText("10.0")

        setupSeekBar()
        switchSelectedMode(SelectedMode.SINGLE)
        setSeekBarFromFrequency(1000.0)
        updateFrequencyLabels(1000.0)
        startUiRefreshLoop()
    }

    private fun setupSeekBar() {
        seekFrequency.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val frequency = progressToFrequency(progress)
                textSliderFreq.text = "Slider: ${formatHz(frequency)} Hz"
                if (!fromUser || suppressSliderCallback) return

                when {
                    mode == Mode.SINGLE -> {
                        toneEngine.currentFrequency = frequency
                        editSingleFreq.setText(formatEdit(frequency))
                        updateFrequencyLabels(frequency)
                    }
                    mode == Mode.SWEEP && isFixed -> {
                        toneEngine.currentFrequency = frequency
                        fixedProgress = frequencyToSweepProgress(frequency)
                        updateFrequencyLabels(frequency)
                        textStatus.text = "Sweep fissato su ${formatHz(frequency)} Hz"
                    }
                    selectedMode == SelectedMode.SINGLE -> {
                        editSingleFreq.setText(formatEdit(frequency))
                        updateFrequencyLabels(frequency)
                    }
                    else -> {
                        val previewProgress = frequencyToSweepProgress(frequency)
                        fixedProgress = previewProgress
                        updateFrequencyLabels(frequency)
                    }
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun switchSelectedMode(target: SelectedMode) {
        selectedMode = target
        val singleSelected = target == SelectedMode.SINGLE
        panelSingleSettings.visibility = if (singleSelected) View.VISIBLE else View.GONE
        panelSweepSettings.visibility = if (singleSelected) View.GONE else View.VISIBLE

        buttonModeSingle.setBackgroundColor(getColorCompat(if (singleSelected) R.color.accentBlue else R.color.panelDark))
        buttonModeSweep.setBackgroundColor(getColorCompat(if (singleSelected) R.color.panelDark else R.color.accentBlue))

        textModeHint.text = if (singleSelected) "Modalità singola" else "Modalità sweep"
        textSweepInfo.text = if (singleSelected) "" else sweepSummaryText()
        if (singleSelected) {
            setSeekBarFromFrequency(parseDouble(editSingleFreq.text.toString(), toneEngine.currentFrequency))
        } else {
            validateSweepInputs()
            val preview = sweepMin + (sweepMax - sweepMin) * fixedProgress.coerceIn(0.0, 1.0)
            setSeekBarFromFrequency(preview.coerceIn(sweepMin, sweepMax))
        }
        updateFixButtonState()
    }

    private fun applySingleFrequency() {
        val frequency = parseDouble(editSingleFreq.text.toString(), 1000.0).coerceIn(1.0, 22000.0)
        editSingleFreq.setText(formatEdit(frequency))
        toneEngine.currentFrequency = frequency
        setSeekBarFromFrequency(frequency)
        updateFrequencyLabels(frequency)
        textStatus.text = if (mode == Mode.SINGLE) "Play singola attivo" else "Frequenza pronta"
    }

    private fun validateSweepInputs() {
        sweepMin = parseDouble(editMinFreq.text.toString(), 200.0).coerceIn(1.0, 22000.0)
        sweepMax = parseDouble(editMaxFreq.text.toString(), 2000.0).coerceIn(1.0, 22000.0)
        sweepSeconds = parseDouble(editSweepSeconds.text.toString(), 10.0).coerceAtLeast(0.2)
        if (sweepMax <= sweepMin) {
            sweepMax = (sweepMin + 1.0).coerceAtMost(22000.0)
        }
        editMinFreq.setText(formatEdit(sweepMin))
        editMaxFreq.setText(formatEdit(sweepMax))
        editSweepSeconds.setText(formatEdit(sweepSeconds))
        textSweepInfo.text = sweepSummaryText()
        if (selectedMode == SelectedMode.SWEEP && mode != Mode.SWEEP) {
            val preview = sweepMin + (sweepMax - sweepMin) * fixedProgress.coerceIn(0.0, 1.0)
            updateFrequencyLabels(preview.coerceIn(sweepMin, sweepMax))
        }
    }

    private fun playSingle() {
        applySingleFrequency()
        mode = Mode.SINGLE
        updateFrequencyDisplayColor(true)
        isFixed = false
        toneEngine.start()
        textStatus.text = "Play singola attivo"
        updateFixButtonState()
    }

    private fun playSweep() {
        validateSweepInputs()
        mode = Mode.SWEEP
        updateFrequencyDisplayColor(true)
        isFixed = false
        sweepStartTime = System.currentTimeMillis() - (fixedProgress * sweepSeconds * 1000.0).toLong()
        toneEngine.currentFrequency = sweepMin + (sweepMax - sweepMin) * fixedProgress.coerceIn(0.0, 1.0)
        toneEngine.start()
        runSweepLoop()
        textStatus.text = "Sweep in esecuzione"
        updateFixButtonState()
    }

    private fun runSweepLoop() {
        sweepHandler.removeCallbacksAndMessages(null)
        sweepHandler.post(object : Runnable {
            override fun run() {
                if (mode != Mode.SWEEP) return
                if (!isFixed) {
                    val elapsed = (System.currentTimeMillis() - sweepStartTime) / 1000.0
                    val progress = (elapsed % sweepSeconds) / sweepSeconds
                    fixedProgress = progress
                    val frequency = sweepMin + (sweepMax - sweepMin) * progress
                    toneEngine.currentFrequency = frequency
                    updateFrequencyLabels(frequency)
                    setSeekBarFromFrequency(frequency)
                }
                sweepHandler.postDelayed(this, 25)
            }
        })
    }

    private fun toggleFixFrequency() {
        if (mode != Mode.SWEEP) return
        isFixed = !isFixed
        if (isFixed) {
            textStatus.text = "Sweep fissato su ${formatHz(toneEngine.currentFrequency)} Hz"
        } else {
                sweepStartTime = System.currentTimeMillis() - (fixedProgress * sweepSeconds * 1000.0).toLong()
            textStatus.text = "Sweep ripreso"
        }
        updateFixButtonState()
    }

    private fun nudgeFrequency(delta: Double) {
        val current = when {
            mode == Mode.SWEEP && isFixed -> toneEngine.currentFrequency
            mode == Mode.SINGLE -> parseDouble(editSingleFreq.text.toString(), toneEngine.currentFrequency)
            selectedMode == SelectedMode.SWEEP -> progressToFrequency(seekFrequency.progress)
            else -> parseDouble(editSingleFreq.text.toString(), progressToFrequency(seekFrequency.progress))
        }

        val nudged = (current + delta).coerceIn(1.0, 22000.0)

        when {
            mode == Mode.SWEEP && isFixed -> {
                toneEngine.currentFrequency = nudged
                fixedProgress = frequencyToSweepProgress(nudged)
                setSeekBarFromFrequency(nudged)
                updateFrequencyLabels(nudged)
                textStatus.text = "Sweep fissato su ${formatHz(nudged)} Hz"
            }
            selectedMode == SelectedMode.SWEEP && mode != Mode.SWEEP -> {
                fixedProgress = frequencyToSweepProgress(nudged)
                setSeekBarFromFrequency(nudged.coerceIn(sweepMin, sweepMax))
                updateFrequencyLabels(nudged.coerceIn(sweepMin, sweepMax))
            }
            else -> {
                editSingleFreq.setText(formatEdit(nudged))
                toneEngine.currentFrequency = nudged
                setSeekBarFromFrequency(nudged)
                updateFrequencyLabels(nudged)
                textStatus.text = if (mode == Mode.SINGLE) "Play singola attivo" else "Frequenza pronta"
            }
        }
    }

    private fun stopAll() {
        updateFrequencyDisplayColor(false)
        mode = Mode.IDLE
        isFixed = false
        sweepHandler.removeCallbacksAndMessages(null)
        toneEngine.stop()
        textStatus.text = "Fermo"
        updateFixButtonState()
    }

    private fun updateFixButtonState() {
    val enabled = mode == Mode.SWEEP
    buttonFixFrequency.isEnabled = enabled
    buttonFixFrequency.alpha = if (enabled) 1f else 0.55f
    val bgRes = if (enabled && isFixed) R.drawable.bg_transport_fix_active else R.drawable.bg_transport_fix
    buttonFixFrequency.background = ContextCompat.getDrawable(this, bgRes)
}

    private fun startUiRefreshLoop() {
        uiHandler.post(object : Runnable {
            override fun run() {
                if (mode == Mode.SINGLE || mode == Mode.SWEEP) {
                    updateFrequencyLabels(toneEngine.currentFrequency)
                }
                uiHandler.postDelayed(this, 100)
            }
        })
    }

    private fun updateFrequencyLabels(frequency: Double) {
        val suffix = if (mode == Mode.SWEEP && isFixed) "  [FISSATA]" else ""
        textCurrentFrequency.text = "${formatHz(frequency)} Hz$suffix"
        updateFrequencyDisplayColor(mode != Mode.IDLE)
        textSliderFreq.text = "Slider: ${formatHz(progressToFrequency(seekFrequency.progress))} Hz"
        textSweepInfo.text = if (selectedMode == SelectedMode.SWEEP) sweepSummaryText() else ""
    }

    private fun sweepSummaryText(): String {
        return "${formatHz(sweepMin)} → ${formatHz(sweepMax)} Hz  •  ${formatHz(sweepSeconds)} s  •  loop"
    }

    private fun toggleSettingsPanel() {
        settingsPanel.visibility = if (settingsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun closeSettingsPanel() {
        settingsPanel.visibility = View.GONE
    }



    private fun updateFrequencyDisplayColor(isPlayingNow: Boolean) {
        val colorRes = if (isPlayingNow) R.color.accentSoft else R.color.textPrimary
        textCurrentFrequency.setTextColor(getColorCompat(colorRes))
    }

    private fun formatHz(value: Double): String = String.format(Locale.ITALY, "%.1f", value)

    private fun formatEdit(value: Double): String = String.format(Locale.US, "%.1f", value)

    private fun parseDouble(raw: String, fallback: Double): Double {
        return raw.replace(',', '.').toDoubleOrNull() ?: fallback
    }

    private fun progressToFrequency(progress: Int): Double = 1.0 + progress / 10.0

    private fun setSeekBarFromFrequency(freq: Double) {
        val clamped = freq.coerceIn(1.0, 22000.0)
        suppressSliderCallback = true
        seekFrequency.progress = ((clamped - 1.0) * 10.0).toInt()
        suppressSliderCallback = false
    }

    private fun frequencyToSweepProgress(freq: Double): Double {
        if (sweepMax <= sweepMin) return 0.0
        return ((freq - sweepMin) / (sweepMax - sweepMin)).coerceIn(0.0, 1.0)
    }

    private fun getColorCompat(colorRes: Int): Int = resources.getColor(colorRes, theme)

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacksAndMessages(null)
        sweepHandler.removeCallbacksAndMessages(null)
        toneEngine.stop()
    }
}
