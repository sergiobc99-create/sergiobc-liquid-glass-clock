package com.glassclock

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.graphics.Typeface
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.CancellationSignal
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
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

/** Pantalla de ajustes: ubicación del tiempo y atajo para añadir el widget. */
class MainActivity : Activity() {

    private lateinit var current: TextView
    private lateinit var results: LinearLayout
    private lateinit var input: EditText
    private lateinit var glassStatus: TextView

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
            setPadding(0, dp(8), 0, dp(20))
        })

        col.addView(TextView(this).apply {
            text = getString(R.string.ui_location)
            typeface = Typeface.DEFAULT_BOLD
        })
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
        row.addView(Button(this).apply {
            text = getString(R.string.ui_search)
            setOnClickListener { search() }
        })
        col.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(results)

        col.addView(Button(this).apply {
            text = getString(R.string.ui_my_location)
            setOnClickListener { useMyLocation() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

        col.addView(TextView(this).apply {
            text = getString(R.string.ui_glass)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(24), 0, 0)
        })
        glassStatus = TextView(this).apply { setPadding(0, dp(4), 0, dp(4)) }
        col.addView(glassStatus)
        col.addView(TextView(this).apply {
            text = getString(R.string.ui_glass_help)
            alpha = 0.75f
            setPadding(0, 0, 0, dp(8))
        })
        col.addView(Button(this).apply {
            text = getString(R.string.ui_pick_image)
            setOnClickListener { pickImage() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        col.addView(Button(this).apply {
            text = getString(R.string.ui_use_wallpaper)
            setOnClickListener { useSystemWallpaper() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        col.addView(Button(this).apply {
            text = getString(R.string.ui_add_widget)
            setOnClickListener { pinWidget() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        setContentView(ScrollView(this).apply { addView(col) })
        showCurrent()
        calibrateFrom(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        calibrateFrom(intent)
    }

    override fun onResume() {
        super.onResume()
        showGlassStatus()
        if (pendingRefresh) {
            pendingRefresh = false
            thread { WidgetUpdater.updateAll(this) }
        }
    }

    private var pendingRefresh = false

    /** Si se abrió tocando el tiempo del widget, aprovechamos para saber dónde está en pantalla. */
    private fun calibrateFrom(i: Intent?) {
        if (i == null) return
        val id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val b = i.sourceBounds ?: return
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val part = i.getIntExtra(WidgetUpdater.EXTRA_PART, WidgetUpdater.PART_RIGHT)
        if (Prefs.saveBounds(this, id, WidgetUpdater.widgetRectFromTouch(b, part))) {
            thread { WidgetUpdater.fullUpdate(this, AppWidgetManager.getInstance(this), id) }
        }
    }

    private fun showGlassStatus() {
        glassStatus.text = getString(
            when (Backdrop.currentSource(this)) {
                Backdrop.Source.CUSTOM -> R.string.ui_src_custom
                Backdrop.Source.WALLPAPER -> R.string.ui_src_wallpaper
                Backdrop.Source.COLORS -> R.string.ui_src_colors
            }
        )
    }

    private fun pickImage() {
        val i = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES)
        } else {
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_IMAGE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (requestCode != REQ_IMAGE || resultCode != RESULT_OK) return
        thread {
            try {
                val screen = Backdrop.screenBounds(this)
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = minOf(1f, maxOf(screen.width(), screen.height()).toFloat() /
                        maxOf(info.size.width, info.size.height))
                    dec.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
                Backdrop.customFile(this).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 93, it) }
                WidgetUpdater.updateAll(this)
                runOnUiThread { showGlassStatus(); toast(R.string.ui_saved_glass) }
            } catch (e: Exception) {
                runOnUiThread { toast(R.string.ui_error) }
            }
        }
    }

    private fun useSystemWallpaper() {
        Backdrop.customFile(this).delete()
        pendingRefresh = true
        if (Build.VERSION.SDK_INT >= 33) {
            if (!Environment.isExternalStorageManager()) {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                )
                return
            }
        } else if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
            return
        }
        pendingRefresh = false
        thread {
            WidgetUpdater.updateAll(this)
            runOnUiThread { showGlassStatus() }
        }
    }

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
        // Descarga inmediata para ver el resultado ya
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
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 7)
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
        if (requestCode == 7 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) useMyLocation()
        if (requestCode == REQ_STORAGE) useSystemWallpaper()
    }

    private fun pinWidget() {
        val mgr = AppWidgetManager.getInstance(this)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, ClockWidgetProvider::class.java), null, null)
        } else {
            Toast.makeText(this, getString(R.string.widget_desc), Toast.LENGTH_LONG).show()
        }
    }

    private fun toast(res: Int) = Toast.makeText(this, getString(res), Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_IMAGE = 21
        private const val REQ_STORAGE = 22
    }
}
