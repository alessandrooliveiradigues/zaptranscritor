package app.zaptranscritor

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

object GroqClient {
    private const val URL = "https://api.groq.com/openai/v1/audio/transcriptions"
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun transcribe(file: File, apiKey: String): String {
        var attempt = 0
        while (true) {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", "whisper-large-v3")
                .addFormDataPart("language", "pt")
                .addFormDataPart("response_format", "json")
                .addFormDataPart("temperature", "0")
                .addFormDataPart("file", file.name, file.asRequestBody("audio/wav".toMediaType()))
                .build()
            val req = Request.Builder()
                .url(URL)
                .header("Authorization", "Bearer $apiKey")
                .post(body)
                .build()
            http.newCall(req).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                if (r.isSuccessful) return JSONObject(txt).getString("text")
                if ((r.code == 429 || r.code >= 500) && attempt < 3) {
                    val wait = r.header("retry-after")?.toDoubleOrNull()?.let { (it * 1000).toLong() }
                        ?: (5000L * (attempt + 1))
                    attempt++
                    Thread.sleep(wait)
                } else {
                    throw IOException("Groq ${r.code}: ${txt.take(200)}")
                }
            }
        }
    }
}
