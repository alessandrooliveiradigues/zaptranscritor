package app.zaptranscritor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

object SmsSender {
    fun send(ctx: Context, phone: String, text: String) {
        check(ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS)
                == PackageManager.PERMISSION_GRANTED) { "permissão de SMS não concedida" }
        val sm: SmsManager = if (Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        }
        val parts = sm.divideMessage(text)
        if (parts.size == 1) sm.sendTextMessage(phone, null, text, null, null)
        else sm.sendMultipartTextMessage(phone, null, parts, null, null)
    }
}
