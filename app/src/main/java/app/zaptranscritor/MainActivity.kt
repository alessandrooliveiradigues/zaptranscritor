package app.zaptranscritor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var store: Store
    private lateinit var etKey: EditText
    private lateinit var etPhone: EditText
    private lateinit var tvFolder: TextView
    private lateinit var tvStatus: TextView

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            store.treeUri = uri.toString()
            store.baselined = false
            store.resetDone()
            tvFolder.text = "Pasta: ${Uri.decode(uri.lastPathSegment ?: uri.toString())}"
        }
    }

    private val askPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            startMonitoring()
        } else {
            Toast.makeText(this, "A permissão de SMS é necessária.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        fun label(t: String) = TextView(this).apply { text = t; setPadding(0, pad, 0, 0) }

        etKey = EditText(this).apply {
            hint = "API Key da Groq (gsk_...)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(store.apiKey)
        }
        etPhone = EditText(this).apply {
            hint = "+5562999999999"
            inputType = InputType.TYPE_CLASS_PHONE
            setText(store.phone)
        }
        tvFolder = TextView(this).apply {
            text = if (store.treeUri.isBlank()) "Pasta: não escolhida"
            else "Pasta: ${Uri.decode(Uri.parse(store.treeUri).lastPathSegment ?: "")}"
        }
        val btnFolder = Button(this).apply {
            text = "Escolher pasta de áudios do WhatsApp"
            setOnClickListener {
                val hint = Uri.parse(
                    "content://com.android.externalstorage.documents/document/primary%3AAndroid%2Fmedia%2Fcom.whatsapp.w4b"
                )
                pickFolder.launch(hint)
            }
        }
        val btnStart = Button(this).apply { text = "Iniciar"; setOnClickListener { onStartClicked() } }
        val btnStop = Button(this).apply {
            text = "Parar"
            setOnClickListener {
                startService(Intent(this@MainActivity, WatcherService::class.java).setAction(WatcherService.ACTION_STOP))
            }
        }
        tvStatus = TextView(this).apply { text = "Status: ${WatcherService.status.value}"; setPadding(0, pad, 0, 0) }

        col.addView(label("API Key Groq")); col.addView(etKey)
        col.addView(label("Telefone que receberá o SMS")); col.addView(etPhone)
        col.addView(label("Pasta")); col.addView(tvFolder); col.addView(btnFolder)
        col.addView(btnStart); col.addView(btnStop)
        col.addView(tvStatus)
        setContentView(ScrollView(this).apply { addView(col) })

        lifecycleScope.launch {
            WatcherService.status.collect { tvStatus.text = "Status: $it" }
        }
    }

    private fun onStartClicked() {
        val key = etKey.text.toString().trim()
        val phone = etPhone.text.toString().replace(Regex("[^+0-9]"), "")
        when {
            key.isEmpty() -> toast("Informe a API Key")
            phone.length < 8 -> toast("Informe o telefone")
            store.treeUri.isBlank() -> toast("Escolha a pasta de áudios")
            else -> {
                store.apiKey = key
                store.phone = phone
                val perms = mutableListOf(Manifest.permission.SEND_SMS)
                if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                askPerms.launch(perms.toTypedArray())
            }
        }
    }

    private fun startMonitoring() {
        ContextCompat.startForegroundService(this, Intent(this, WatcherService::class.java))
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
