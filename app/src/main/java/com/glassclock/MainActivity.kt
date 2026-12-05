package com.glassclock

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.concurrent.thread

/** Ajustes: calibración del cristal, ubicación del tiempo y atajo para añadir el widget. */
class MainActivity : Activity() {

    private lateinit var current: TextView
    private lateinit var results: LinearLayout
    private lateinit var input: EditText
    private lateinit var calibStatus: TextView
    private lateinit var btnStart: Button
    private lateinit var btnPick: Button
    private lateinit var btnCancel: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }

        col.addView(TextView(this).apply {
            text = getString(R.string.ui_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.DEFAULT_BOLD
        })
        col.addView(TextView(this).apply {
            text = getString(R.string.ui_help)
            alpha = 0.75f
            setPadding(0, dp(8), 0, dp(16))
        })

        // ---------- Calibración ----------
        col.addView(header(R.string.ui_glass))
        calibStatus = TextView(this).apply { setPadding(0, dp(4), 0, dp(4)) }
        col.addView(calibStatus)
        col.addView(TextView(this).apply {
            text = getString(R.string.ui_glass_help)
            alpha = 0.75f
            setPadding(0, 0, 0, dp(8))
        })
        btnStart = button(R.string.ui_calib_start) { startCalibration() }
        btnPick = button(R.string.ui_calib_pick) { pickScreenshot() }
        btnCancel = button(R.string.ui_calib_cancel) { cancelCalibration() }
        col.addView(btnStart, full())
        col.addView(btnPick, full())
        col.addView(btnCancel, full())

        // ---------- Tiempo ----------
        col.addView(header(R.string.ui_location).apply { setPadding(0, dp(24), 0, 0) })
        current = TextView(this).apply { setPadding(0, dp(4), 0, dp(12)) }
        col.addView(current)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = getString(R.string.ui_search_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSingleLine()
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(button(R.string.ui_search) { search() })
        col.addView(row, full())
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(results)
        col.addView(button(R.string.ui_my_location) { useMyLocation() }, full().apply { topMargin = dp(12) })

        col.addView(button(R.string.ui_add_widget) { pinWidget() }, full().apply { topMargin = dp(24) })

        setContentView(ScrollView(this).apply { addView(col) })
        showCurrent()
    }

    override fun onResume() {
        super.onResume()
        showCalibState()
    }

    // ------------------------------------------------------------------ calibración

    private fun showCalibState() {
        val calibrating = Prefs.calibrating(this)
        val ids = WidgetUpdater.ids(this)
        calibStatus.text = getString(
            when {
                ids.isEmpty() -> R.string.ui_calib_no_widget
                calibrating -> R.string.ui_calib_active
                ids.all { Backdrop.isCalibrated(this, it) } -> R.string.ui_calib_done
                else -> R.string.ui_calib_none
            }
        )
        btnStart.visibility = if (calibrating) View.GONE else View.VISIBLE
        btnPick.visibility = if (calibrating) View.VISIBLE else View.GONE
        btnCancel.visibility = if (calibrating) View.VISIBLE else View.GONE
    }

    private fun startCalibration() {
        if (WidgetUpdater.ids(this).isEmpty()) {
            toast(R.string.ui_calib_no_widget); return
        }
        Prefs.setCalibrating(this, true)
        thread { WidgetUpdater.updateAll(this) }
        showCalibState()
        Toast.makeText(this, getString(R.string.ui_calib_go_home), Toast.LENGTH_LONG).show()
        // Lleva a la pantalla de inicio para hacer la captura
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun cancelCalibration() {
        Prefs.setCalibrating(this, false)
        thread { WidgetUpdater.updateAll(this) }
        showCalibState()
    }

    private fun pickScreenshot() {
        val i = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES)
        else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_SHOT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_SHOT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        calibStatus.text = getString(R.string.ui_calib_working)
        thread {
            val n = try {
                val shot = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { dec, _, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val done = Calibration.apply(this, shot)
                shot.recycle()
                done
            } catch (e: Exception) {
                -1
            }
            if (n > 0) {
                Prefs.setCalibrating(this, false)
                WidgetUpdater.clearCache(this)
                WidgetUpdater.updateAll(this)
            }
            runOnUiThread {
                when {
                    n > 0 -> toast(R.string.ui_calib_ok)
                    n == 0 -> toast(R.string.ui_calib_not_found)
                    else -> toast(R.string.ui_error)
                }
                showCalibState()
            }
        }
    }

    // ------------------------------------------------------------------ tiempo

    private fun showCurrent() {
        val w = Prefs.weather(this)
        val loc = Prefs.location(this)
        current.text = when {
            w != null -> "${w.city} · ${w.temp}° · ${getString(WeatherStyle.label(w.code))}  ↑${w.hi}° ↓${w.lo}°"
            loc != null -> loc.name
            else -> getString(R.string.ui_none)
        }
    }

    private fun search() {
        val q = input.text.toString().trim()
        if (q.length < 2) return
        results.removeAllViews()
        results.addView(TextView(this).apply { text = getString(R.string.ui_searching); setPadding(0, dp(8), 0, dp(8)) })
        thread {
            val list = try { WeatherApi.search(q) } catch (e: Exception) { null }
            runOnUiThread {
                results.removeAllViews()
                when {
                    list == null -> toast(R.string.ui_error)
                    list.isEmpty() -> toast(R.string.ui_no_results)
                    else -> list.forEach { place ->
                        results.addView(TextView(this).apply {
                            text = if (place.detail.isBlank()) place.name else "${place.name}\n${place.detail}"
                            setPadding(dp(4), dp(10), dp(4), dp(10))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                            setOnClickListener { choose(place) }
                        })
                    }
                }
            }
        }
    }

    private fun choose(place: Place) {
        Prefs.saveLocation(this, place)
        results.removeAllViews()
        input.setText("")
        current.text = place.name
        toast(R.string.ui_saved)
        WeatherWorker.schedule(this)
        thread {
            try {
                Prefs.saveWeather(this, WeatherApi.fetch(place))
                WidgetUpdater.refreshDynamic(this)
                runOnUiThread { showCurrent() }
            } catch (e: Exception) {
                WeatherWorker.runNow(this)
            }
        }
    }

    private fun useMyLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOC)
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        val enabled = lm.getProviders(true)
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in enabled }
        if (provider == null) { toast(R.string.ui_loc_error); return }
        try {
            lm.getCurrentLocation(provider, CancellationSignal(), mainExecutor) { loc: Location? ->
                val l = loc ?: try { lm.getLastKnownLocation(provider) } catch (e: SecurityException) { null }
                if (l == null) toast(R.string.ui_loc_error) else resolveName(l)
            }
        } catch (e: SecurityException) {
            toast(R.string.ui_loc_error)
        }
    }

    private fun resolveName(l: Location) {
        thread {
            val name = try {
                @Suppress("DEPRECATION")
                val a = Geocoder(this, Locale.getDefault()).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()
                a?.locality ?: a?.subAdminArea ?: a?.adminArea
            } catch (e: Exception) { null }
            val label = name ?: String.format(Locale.US, "%.2f, %.2f", l.latitude, l.longitude)
            runOnUiThread { choose(Place(label, "", l.latitude, l.longitude)) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOC && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) useMyLocation()
    }

    private fun pinWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, ClockWidgetProvider::class.java), null, null)
        } else {
            Toast.makeText(this, getString(R.string.widget_desc), Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------------ utilidades

    private fun header(res: Int) = TextView(this).apply {
        text = getString(res)
        typeface = Typeface.DEFAULT_BOLD
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    }

    private fun button(res: Int, onClick: () -> Unit) = Button(this).apply {
        text = getString(res)
        setOnClickListener { onClick() }
    }

    private fun full() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    private fun toast(res: Int) = Toast.makeText(this, getString(res), Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_SHOT = 21
        private const val REQ_LOC = 7
    }
}
