package com.jo.notifsimulator

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.switchmaterial.SwitchMaterial

class MainActivity : AppCompatActivity(), SimLogStore.Listener {

    private lateinit var contentContainer: LinearLayout
    private lateinit var txtPermissionStatus: TextView
    private lateinit var txtStats: TextView
    private lateinit var quickFireRow: LinearLayout
    private lateinit var chipGroupPresets: ChipGroup
    private lateinit var inputSender: EditText
    private lateinit var inputGroupTitle: EditText
    private lateinit var inputMessage: EditText
    private lateinit var inputNotifId: EditText
    private lateinit var switchReply: SwitchMaterial
    private lateinit var switchAppend: SwitchMaterial
    private lateinit var switchAutoReply: SwitchMaterial
    private lateinit var switchHighPriority: SwitchMaterial
    private lateinit var switchOngoing: SwitchMaterial
    private lateinit var chipGroupDelay: ChipGroup
    private lateinit var txtEventLogs: TextView
    private lateinit var txtAdbCheatsheet: TextView

    private var selectedPreset: NotifPreset = NotifPreset.WHATSAPP
    private val presetChips = LinkedHashMap<NotifPreset, Chip>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshUi()
        val msg = if (granted) "Permission notifications accordée" else "Permission refusée"
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        NotificationSimulator.ensureChannels(this)
        bindViews()
        setupInsets()
        setupQuickFireRow()
        setupPresetChips()
        setupActions()
        applyPresetToForm(NotifPreset.WHATSAPP)
        renderAdbCheatsheet()
        requestNotificationPermissionIfNeeded()
        refreshUi()
    }

    override fun onStart() {
        super.onStart()
        SimLogStore.addListener(this)
        refreshUi()
    }

    override fun onStop() {
        SimLogStore.removeListener(this)
        super.onStop()
    }

    override fun onStoreUpdated() {
        refreshUi()
    }

    private fun bindViews() {
        contentContainer = findViewById(R.id.contentContainer)
        txtPermissionStatus = findViewById(R.id.txtPermissionStatus)
        txtStats = findViewById(R.id.txtStats)
        quickFireRow = findViewById(R.id.quickFireRow)
        chipGroupPresets = findViewById(R.id.chipGroupPresets)
        inputSender = findViewById(R.id.inputSender)
        inputGroupTitle = findViewById(R.id.inputGroupTitle)
        inputMessage = findViewById(R.id.inputMessage)
        inputNotifId = findViewById(R.id.inputNotifId)
        switchReply = findViewById(R.id.switchReply)
        switchAppend = findViewById(R.id.switchAppend)
        switchAutoReply = findViewById(R.id.switchAutoReply)
        switchHighPriority = findViewById(R.id.switchHighPriority)
        switchOngoing = findViewById(R.id.switchOngoing)
        chipGroupDelay = findViewById(R.id.chipGroupDelay)
        txtEventLogs = findViewById(R.id.txtEventLogs)
        txtAdbCheatsheet = findViewById(R.id.txtAdbCheatsheet)
    }

    private fun setupInsets() {
        val basePad = resources.displayMetrics.density.let { (16 * it).toInt() }
        ViewCompat.setOnApplyWindowInsetsListener(contentContainer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(basePad, basePad + bars.top, basePad, basePad + bars.bottom)
            insets
        }
    }

    private fun setupQuickFireRow() {
        val quickPresets = listOf(
            NotifPreset.WHATSAPP,
            NotifPreset.WHATSAPP_GROUP,
            NotifPreset.SMS,
            NotifPreset.SNAPCHAT,
            NotifPreset.INSTAGRAM_DM,
            NotifPreset.DISCORD,
            NotifPreset.MESSENGER,
            NotifPreset.CALL,
            NotifPreset.STACK_GROUP,
            NotifPreset.BIG_PICTURE,
            NotifPreset.PROGRESS
        )

        val dp = resources.displayMetrics.density
        for (preset in quickPresets) {
            val btn = MaterialButton(this).apply {
                text = preset.label
                isAllCaps = false
                textSize = 12f
                cornerRadius = (10 * dp).toInt()
                backgroundTintList = ColorStateList.valueOf(preset.accentColor)
                val isBrightYellow = (preset == NotifPreset.SNAPCHAT)
                setTextColor(if (isBrightYellow) Color.parseColor("#111827") else Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (8 * dp).toInt()
                }
                setOnClickListener {
                    selectPresetAndApply(preset)
                    NotificationSimulator.post(
                        this@MainActivity,
                        NotificationSimulator.SimRequest(
                            preset = preset,
                            autoReply = switchAutoReply.isChecked
                        )
                    )
                }
            }
            quickFireRow.addView(btn)
        }
    }

    private fun setupPresetChips() {
        for (preset in NotifPreset.entries) {
            val chip = Chip(this).apply {
                text = preset.label
                isCheckable = true
                isCheckedIconVisible = false
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                chipBackgroundColor = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.surface_input)
                )
                chipStrokeWidth = resources.displayMetrics.density
                chipStrokeColor = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.border_subtle)
                )
                setOnClickListener {
                    applyPresetToForm(preset)
                }
            }
            presetChips[preset] = chip
            chipGroupPresets.addView(chip)
        }
        presetChips[NotifPreset.WHATSAPP]?.isChecked = true
    }

    private fun selectPresetAndApply(preset: NotifPreset) {
        presetChips[preset]?.isChecked = true
        applyPresetToForm(preset)
    }

    private fun applyPresetToForm(preset: NotifPreset) {
        selectedPreset = preset
        inputSender.setText(preset.defaultSender)
        inputGroupTitle.setText(preset.defaultGroupTitle)
        inputMessage.setText(preset.defaultMessage)
        inputNotifId.setText(preset.defaultId.toString())
        switchReply.isChecked = preset.supportsReplyByDefault
        switchHighPriority.isChecked = true
        switchOngoing.isChecked = preset.defaultOngoing
        updateChipTint()
    }

    private fun updateChipTint() {
        for ((preset, chip) in presetChips) {
            val bg = if (preset == selectedPreset) {
                ContextCompat.getColor(this, R.color.primary)
            } else {
                ContextCompat.getColor(this, R.color.surface_input)
            }
            chip.chipBackgroundColor = ColorStateList.valueOf(bg)
        }
    }

    private fun setupActions() {
        txtPermissionStatus.setOnClickListener {
            requestNotificationPermissionIfNeeded()
        }

        findViewById<MaterialButton>(R.id.btnNewId).setOnClickListener {
            val id = SimLogStore.nextAutoId(this)
            inputNotifId.setText(id.toString())
        }

        findViewById<MaterialButton>(R.id.btnSend).setOnClickListener {
            if (!NotificationSimulator.hasPostPermission(this)) {
                requestNotificationPermissionIfNeeded()
                return@setOnClickListener
            }
            val req = buildRequestFromForm()
            val ok = NotificationSimulator.post(this, req)
            if (ok && req.delaySeconds > 0) {
                Toast.makeText(this, "Envoi programmé dans ${req.delaySeconds}s", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<MaterialButton>(R.id.btnBurst).setOnClickListener {
            if (!NotificationSimulator.hasPostPermission(this)) {
                requestNotificationPermissionIfNeeded()
                return@setOnClickListener
            }
            val req = buildRequestFromForm()
            NotificationSimulator.postBurst(this, req, count = 3, intervalMs = 1100L)
        }

        findViewById<MaterialButton>(R.id.btnClearAll).setOnClickListener {
            NotificationSimulator.clearAll(this)
            Toast.makeText(this, "Notifications effacées", Toast.LENGTH_SHORT).show()
        }

        findViewById<MaterialButton>(R.id.btnClearLogs).setOnClickListener {
            SimLogStore.clearLogs(this)
        }

        findViewById<MaterialButton>(R.id.btnCopyAdb).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ADB Notif Simulator", txtAdbCheatsheet.text))
            Toast.makeText(this, "Commandes ADB copiées", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildRequestFromForm(): NotificationSimulator.SimRequest {
        val preset = selectedPreset
        val sender = inputSender.text.toString().ifBlank { preset.defaultSender }
        val groupTitle = inputGroupTitle.text.toString().trim()
        val message = inputMessage.text.toString().ifBlank { preset.defaultMessage }
        val id = inputNotifId.text.toString().toIntOrNull()?.takeIf { it > 0 } ?: preset.defaultId
        val delaySeconds = when (chipGroupDelay.checkedChipId) {
            R.id.chipDelay3 -> 3
            R.id.chipDelay5 -> 5
            R.id.chipDelay10 -> 10
            else -> 0
        }
        return NotificationSimulator.SimRequest(
            preset = preset,
            id = id,
            sender = sender,
            groupTitle = groupTitle,
            text = message,
            enableReply = switchReply.isChecked,
            appendToThread = switchAppend.isChecked,
            highPriority = switchHighPriority.isChecked,
            ongoing = switchOngoing.isChecked,
            autoReply = switchAutoReply.isChecked,
            delaySeconds = delaySeconds
        )
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !NotificationSimulator.hasPostPermission(this)
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun refreshUi() {
        val granted = NotificationSimulator.hasPostPermission(this)
        if (granted) {
            txtPermissionStatus.text = "Permission notifications : ACCORDÉE ✅"
            txtPermissionStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
        } else {
            txtPermissionStatus.text = "Permission notifications : REFUSÉE ❌ (appuyer pour activer)"
            txtPermissionStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
        }

        val snap = SimLogStore.getSnapshot(this)
        txtStats.text = "Envoyées : ${snap.sentCount}  •  Réponses : ${snap.replyCount}  •  Actions : ${snap.actionCount}"

        txtEventLogs.text = if (snap.logs.isEmpty()) {
            "Aucun événement pour le moment."
        } else {
            snap.logs.joinToString("\n")
        }
    }

    private fun renderAdbCheatsheet() {
        txtAdbCheatsheet.text = """
# WhatsApp + réponse directe (auto-réponse activée)
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset whatsapp --es sender "Alice" --es text "On se voit à 20h ?" --ez auto_reply true

# SMS / Snapchat / Instagram / Discord / Appel / Pile
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset sms --es sender "+33612345678" --es text "Code: 4921"
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset snapchat --es sender "Camille"
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset instagram --es sender "@sarah" --es text "Check tes DM"
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset whatsapp_group --es group_title "Équipe" --es sender "Lucas" --es text "Dispo ?"
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset call --es sender "Maman"
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.POST --es preset group

# Rafale x4 & Effacer & Status logcat
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.BURST --es preset whatsapp --ei count 4 --ei interval_ms 800
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.CLEAR
adb shell am broadcast -p com.jo.notifsimulator -a com.jo.notifsimulator.STATUS
        """.trimIndent()
    }
}
