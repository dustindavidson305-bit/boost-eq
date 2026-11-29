package com.delukz.boosteq

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

@UnstableApi
class MainActivity : ComponentActivity() {

    private lateinit var store: EqStore
    private lateinit var processor: EqAudioProcessor
    private var player: ExoPlayer? = null

    private lateinit var switchEq: Switch
    private lateinit var txtNowPlaying: TextView
    private lateinit var listPlaylist: ListView
    private lateinit var btnPlayPause: Button
    private lateinit var seekProgress: SeekBar
    private lateinit var txtPosition: TextView
    private lateinit var txtDuration: TextView
    private lateinit var seekPreamp: SeekBar
    private lateinit var txtPreampValue: TextView
    private lateinit var txtClipWarning: TextView
    private lateinit var presetRow: LinearLayout
    private lateinit var bandsContainer: LinearLayout
    private lateinit var switchSystem: Switch
    private lateinit var txtSystemStatus: TextView

    private val bandSliders = mutableListOf<VerticalSeekBar>()
    private val bandValueLabels = mutableListOf<TextView>()

    private val trackUris = mutableListOf<Uri>()
    private val trackNames = mutableListOf<String>()
    private lateinit var playlistAdapter: ArrayAdapter<String>

    private val handler = Handler(Looper.getMainLooper())
    private var lastClipCount = 0L
    private var cleanPolls = 0
    private var systemModeOn = false

    private val progressTick = object : Runnable {
        override fun run() {
            updateProgress()
            pollClip()
            handler.postDelayed(this, 500)
        }
    }

    private val openFiles = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.map { uri ->
                takeReadPermission(uri)
                uri to displayName(uri)
            }
            addTracks(picked)
        }
    }

    private val openFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            takeReadPermission(uri)
            val root = DocumentFile.fromTreeUri(this, uri)
            val found = mutableListOf<Pair<Uri, String>>()
            if (root != null) collectAudio(root, found)
            found.sortBy { it.second.lowercase() }
            if (found.isEmpty()) {
                Toast.makeText(this, "No audio files found in that folder", Toast.LENGTH_LONG).show()
            } else {
                addTracks(found)
            }
        }
    }

    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* result doesn't block the service; notification may just be silent */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = EqStore(this)
        store.loadState()
        systemModeOn = getSharedPreferences(EqStore.PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_SYSTEM_ON, false)

        switchEq = findViewById(R.id.switchEq)
        txtNowPlaying = findViewById(R.id.txtNowPlaying)
        listPlaylist = findViewById(R.id.listPlaylist)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        seekProgress = findViewById(R.id.seekProgress)
        txtPosition = findViewById(R.id.txtPosition)
        txtDuration = findViewById(R.id.txtDuration)
        seekPreamp = findViewById(R.id.seekPreamp)
        txtPreampValue = findViewById(R.id.txtPreampValue)
        txtClipWarning = findViewById(R.id.txtClipWarning)
        presetRow = findViewById(R.id.presetRow)
        bandsContainer = findViewById(R.id.bandsContainer)
        switchSystem = findViewById(R.id.switchSystem)
        txtSystemStatus = findViewById(R.id.txtSystemStatus)

        setupPlayer()
        setupBandSliders()
        setupPreamp()
        setupPresets()
        setupTransport()
        setupSystemSwitch()

        switchEq.isChecked = EqState.eqEnabled
        switchEq.setOnCheckedChangeListener { _, checked ->
            EqState.eqEnabled = checked
            store.saveState()
            applyToSystemService()
        }

        playlistAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, trackNames)
        listPlaylist.adapter = playlistAdapter
        listPlaylist.setOnItemClickListener { _, _, position, _ ->
            player?.seekTo(position, 0)
            player?.play()
        }

        handler.post(progressTick)
    }

    // ---------- player ----------

    private fun setupPlayer() {
        processor = EqAudioProcessor()
        val p = ExoPlayer.Builder(this)
            .setRenderersFactory(EqRenderersFactory(this, processor))
            .build()
        player = p
        p.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = p.currentMediaItemIndex
                txtNowPlaying.text = trackNames.getOrNull(idx)?.let { "♪ $it" } ?: "No song loaded"
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                btnPlayPause.text = if (isPlaying) "⏸ Pause" else "▶ Play"
            }
        })
    }

    private fun setupTransport() {
        findViewById<Button>(R.id.btnOpenFiles).setOnClickListener {
            openFiles.launch(arrayOf("audio/*"))
        }
        findViewById<Button>(R.id.btnOpenFolder).setOnClickListener {
            openFolder.launch(null)
        }
        btnPlayPause.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (trackUris.isEmpty()) {
                Toast.makeText(this, "Open some music first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (p.isPlaying) p.pause() else p.play()
        }
        findViewById<Button>(R.id.btnPrev).setOnClickListener { player?.seekToPrevious() }
        findViewById<Button>(R.id.btnNext).setOnClickListener { player?.seekToNext() }
        seekProgress.max = 1000
        seekProgress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val p = player ?: return
                    val dur = p.duration
                    if (dur > 0) p.seekTo(dur * progress / 1000)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun addTracks(tracks: List<Pair<Uri, String>>) {
        val startIndex = trackUris.size
        val items = tracks.map { (uri, name) ->
            trackUris.add(uri)
            trackNames.add(name)
            MediaItem.Builder()
                .setUri(uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
                .build()
        }
        playlistAdapter.notifyDataSetChanged()
        val p = player ?: return
        if (startIndex == 0) {
            p.setMediaItems(items)
            p.prepare()
            p.play()
        } else {
            p.addMediaItems(items)
        }
    }

    private fun takeReadPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: Exception) {
            // Some providers don't grant persistable permission; the session grant still works.
        }
    }

    private fun displayName(uri: Uri): String {
        var name: String? = null
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) name = cursor.getString(idx)
                    }
                }
        } catch (e: Exception) {
            name = null
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Unknown track"
    }

    private fun collectAudio(dir: DocumentFile, out: MutableList<Pair<Uri, String>>) {
        val children = try {
            dir.listFiles()
        } catch (e: Exception) {
            emptyArray()
        }
        for (child in children) {
            if (child.isDirectory) {
                collectAudio(child, out)
            } else if (child.isFile && isAudio(child)) {
                out.add(child.uri to (child.name ?: "Unknown track"))
            }
        }
    }

    private fun isAudio(file: DocumentFile): Boolean {
        val type = file.type
        if (type != null && type.startsWith("audio")) return true
        val name = file.name?.lowercase() ?: return false
        return AUDIO_EXTENSIONS.any { name.endsWith(it) }
    }

    private fun updateProgress() {
        val p = player ?: return
        val dur = p.duration
        val pos = p.currentPosition
        if (dur > 0) {
            seekProgress.progress = (pos * 1000 / dur).toInt()
            txtDuration.text = formatTime(dur)
        }
        txtPosition.text = formatTime(pos)
    }

    private fun formatTime(ms: Long): String {
        if (ms < 0) return "0:00"
        val totalSec = ms / 1000
        return "%d:%02d".format(totalSec / 60, totalSec % 60)
    }

    // ---------- EQ UI ----------

    private fun setupBandSliders() {
        bandsContainer.removeAllViews()
        bandSliders.clear()
        bandValueLabels.clear()
        val sliderHeightPx = (175 * resources.displayMetrics.density).toInt()
        val colWidthPx = (64 * resources.displayMetrics.density).toInt()
        for (i in 0 until EqState.BAND_COUNT) {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(colWidthPx, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val valueLabel = TextView(this).apply {
                text = formatDb(EqState.bandGainsDb[i])
                setTextColor(0xFFBBBBBB.toInt())
                textSize = 11f
                gravity = Gravity.CENTER
            }
            val slider = VerticalSeekBar(this).apply {
                max = 300
                progress = ((EqState.bandGainsDb[i] + 15f) * 10).toInt()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, sliderHeightPx
                )
            }
            val freqLabel = TextView(this).apply {
                text = EqState.FREQUENCY_LABELS[i]
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 12f
                gravity = Gravity.CENTER
            }
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val db = progress / 10f - 15f
                    EqState.setBand(i, db)
                    valueLabel.text = formatDb(db)
                    store.saveState()
                    applyToSystemService()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
            column.addView(valueLabel)
            column.addView(slider)
            column.addView(freqLabel)
            bandsContainer.addView(column)
            bandSliders.add(slider)
            bandValueLabels.add(valueLabel)
        }
    }

    private fun refreshBandUi() {
        for (i in 0 until EqState.BAND_COUNT) {
            bandSliders.getOrNull(i)?.progress = ((EqState.bandGainsDb[i] + 15f) * 10).toInt()
            bandValueLabels.getOrNull(i)?.text = formatDb(EqState.bandGainsDb[i])
        }
    }

    private fun formatDb(db: Float): String = if (db >= 0) "+%.1f".format(db) else "%.1f".format(db)

    private fun setupPreamp() {
        seekPreamp.max = 150
        seekPreamp.progress = (EqState.preampDb * 10).toInt()
        txtPreampValue.text = "Boost: +%.1f dB".format(EqState.preampDb)
        seekPreamp.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val db = progress / 10f
                EqState.preampDb = db
                txtPreampValue.text = "Boost: +%.1f dB".format(db)
                if (fromUser) {
                    store.saveState()
                    applyToSystemService()
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun pollClip() {
        val count = processor.chain.clipCount
        val delta = count - lastClipCount
        lastClipCount = count
        if (delta > 500) {
            txtClipWarning.visibility = View.VISIBLE
            cleanPolls = 0
        } else if (delta == 0L) {
            cleanPolls++
            if (cleanPolls >= 4) txtClipWarning.visibility = View.GONE
        }
    }

    // ---------- presets ----------

    private fun setupPresets() {
        rebuildPresetChips()
        findViewById<Button>(R.id.btnSavePreset).setOnClickListener {
            val input = EditText(this).apply { hint = "Preset name" }
            AlertDialog.Builder(this)
                .setTitle("Save preset")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        store.saveCustomPreset(name, EqState.bandGainsDb)
                        rebuildPresetChips()
                        Toast.makeText(this, "Saved \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun rebuildPresetChips() {
        presetRow.removeAllViews()
        for (preset in Presets.BUILT_INS) {
            presetRow.addView(chip(preset.name) { applyPreset(preset) })
        }
        for (preset in store.customPresets()) {
            val btn = chip(preset.name) { applyPreset(preset) }
            btn.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Delete preset?")
                    .setMessage("Remove \"${preset.name}\"?")
                    .setPositiveButton("Delete") { _, _ ->
                        store.deleteCustomPreset(preset.name)
                        rebuildPresetChips()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }
            presetRow.addView(btn)
        }
    }

    private fun chip(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8 * resources.displayMetrics.density).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun applyPreset(preset: Presets.Preset) {
        EqState.applyGains(preset.gains)
        refreshBandUi()
        store.saveState()
        applyToSystemService()
    }

    // ---------- system-wide mode ----------

    private fun setupSystemSwitch() {
        switchSystem.isChecked = systemModeOn
        updateSystemStatus()
        switchSystem.setOnCheckedChangeListener { _, checked ->
            systemModeOn = checked
            getSharedPreferences(EqStore.PREFS_NAME, MODE_PRIVATE)
                .edit().putBoolean(KEY_SYSTEM_ON, checked).apply()
            if (checked) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                ContextCompat.startForegroundService(
                    this, Intent(this, SystemEqService::class.java)
                )
                Toast.makeText(this, "System-wide mode on", Toast.LENGTH_SHORT).show()
            } else {
                startService(
                    Intent(this, SystemEqService::class.java).setAction(SystemEqService.ACTION_STOP)
                )
            }
            handler.postDelayed({ updateSystemStatus() }, 800)
        }
    }

    private fun updateSystemStatus() {
        txtSystemStatus.text = if (systemModeOn) {
            val bands = SystemEqService.deviceBandCount
            if (bands > 0) {
                "On — your phone's built-in EQ has $bands bands, and the 15 sliders are mapped onto them. " +
                    "Boost goes through the loudness enhancer. Some apps use their own audio session and won't be affected."
            } else {
                "On — applying through your phone's built-in EQ and loudness enhancer. " +
                    "Some apps use their own audio session and won't be affected."
            }
        } else {
            "Off. When on, Boost EQ shapes other apps' sound using your phone's built-in EQ — " +
                "some apps ignore the shared audio session, so it can't reach everything without root."
        }
    }

    private fun applyToSystemService() {
        if (!systemModeOn) return
        startService(
            Intent(this, SystemEqService::class.java).setAction(SystemEqService.ACTION_APPLY)
        )
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressTick)
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        private const val KEY_SYSTEM_ON = "system_on"
        private val AUDIO_EXTENSIONS = listOf(
            ".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".wma", ".aif", ".aiff"
        )
    }
}
