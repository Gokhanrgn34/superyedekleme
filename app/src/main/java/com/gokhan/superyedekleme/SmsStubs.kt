package com.gokhan.superyedekleme

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.provider.Telephony

/*
 * Android, bir uygulamanın SMS veritabanına yazabilmesi için onu "varsayılan SMS uygulaması" olarak ister.
 * Geri yükleme sırasında uygulama kısa süre varsayılan olur; bu bileşenler o sırada gelen SMS'lerin
 * kaybolmaması için gereklidir. Uygulama tam bir mesajlaşma uygulaması değildir.
 */

class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        val body = StringBuilder()
        for (m in msgs) body.append(m.messageBody ?: "")
        val first = msgs[0]
        val cv = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, first.originatingAddress ?: "")
            put(Telephony.Sms.BODY, body.toString())
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, first.timestampMillis)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
        }
        try {
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, cv)
        } catch (e: Exception) {
        }
    }
}

class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // MMS bu uygulamada işlenmez.
    }
}

class ComposeSmsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}

class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
