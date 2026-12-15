package app.zaptranscritor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WatcherService : Service() {

    companion object {
        const val ACTION_STOP = "app.zaptranscritor.STOP"
        private const val CHANNEL = "watcher"
        private const val NOTIF_ID = 1
        private const val POLL_MS = 10_000L
        private const val MIN_AGE_MS = 3_000L     // evita pegar arquivo ainda sendo gravado
        private const val MAX_SMS_CHARS = 1000    // limite do texto enviado por SMS
        private const val MAX_ATTEMPTS = 3
        private val EXT = setOf("opus", "ogg", "m4a", "mp3", "aac", "amr")

        val status = MutableStateFlow("Parado")
        @Volatile var running = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification("Monitorando…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        if (job == null) {
            running = true
            cacheDir.listFiles()?.filter { it.name.startsWith("chunk_") }?.forEach { it.delete() }
            job = scope.launch { loop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        job?.cancel()
        scope.cancel()
        status.value = "Parado"
        super.onDestroy()
    }

    private suspend fun loop() {
        val store = Store(applicationContext)
        val attempts = HashMap<String, Int>()
        while (currentCoroutineContext().isActive) {
            try {
                cycle(store, attempts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setStatus("Erro: ${e.message}")
            }
            delay(POLL_MS)
        }
    }

    private fun cycle(store: Store, attempts: MutableMap<String, Int>) {
        if (store.treeUri.isBlank()) { setStatus("Pasta não configurada"); return }
        val root = DocumentFile.fromTreeUri(this, Uri.parse(store.treeUri))
        if (root == null || !root.canRead()) { setStatus("Sem acesso à pasta — escolha novamente"); return }

        val files = ArrayList<DocumentFile>()
        scan(root, files)

        // Primeira execução: ignora o histórico existente.
        if (!store.baselined) {
            store.markDone(files.map { it.uri.toString() })
            store.baselined = true
            setStatus("Monitorando (${files.size} áudios antigos ignorados)")
            return
        }

        val done = store.doneSet()
        val now = System.currentTimeMillis()
        val pending = files
            .filter { it.uri.toString() !in done && now - it.lastModified() > MIN_AGE_MS }
            .sortedBy { it.lastModified() }

        if (pending.isEmpty()) { setStatus("Monitorando — aguardando novos áudios"); return }
        for (f in pending) process(f, store, attempts)
    }

    /** Percorre subpastas (WhatsApp Business cria uma por dia) e ignora "Sent" (enviados). */
    private fun scan(dir: DocumentFile, out: MutableList<DocumentFile>) {
        for (f in dir.listFiles()) {
            if (f.isDirectory) {
                if (f.name.equals("Sent", ignoreCase = true)) continue
                scan(f, out)
            } else {
                val ext = f.name?.substringAfterLast('.', "")?.lowercase()
                if (ext != null && ext in EXT) out.add(f)
            }
        }
    }

    private fun process(f: DocumentFile, store: Store, attempts: MutableMap<String, Int>) {
        val id = f.uri.toString()
        val chunks = ArrayList<java.io.File>()
        try {
            setStatus("Transcrevendo ${f.name}…")
            chunks += AudioConverter.toWavChunks(this, f.uri, cacheDir)
            val sb = StringBuilder()
            for (c in chunks) {
                val t = GroqClient.transcribe(c, store.apiKey).trim()
                if (t.isNotEmpty()) { if (sb.isNotEmpty()) sb.append(' '); sb.append(t) }
            }
            val text = sb.toString()
            if (text.isNotBlank()) {
                val stamp = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date(f.lastModified()))
                var msg = "Transcrição ($stamp): $text"
                if (msg.length > MAX_SMS_CHARS) msg = msg.take(MAX_SMS_CHARS - 1) + "…"
                SmsSender.send(this, store.phone, msg)
            }
            store.markDone(listOf(id))
            setStatus("OK: ${f.name}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val n = (attempts[id] ?: 0) + 1
            attempts[id] = n
            if (n >= MAX_ATTEMPTS) store.markDone(listOf(id))
            setStatus("Falha ($n/$MAX_ATTEMPTS) ${f.name}: ${e.message}")
        } finally {
            chunks.forEach { it.delete() }
        }
    }

    private fun setStatus(s: String) {
        status.value = s
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(s))
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "Monitoramento", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun notification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Zap Transcritor")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
}
