package com.appbucket.laterbox

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Share -> LaterBox: saves at once and closes, without showing a screen. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        val saved = intent?.action == Intent.ACTION_SEND &&
            !(text.isNullOrBlank() && subject.isNullOrBlank()) &&
            Inbox.add(this, text, subject)
        Toast.makeText(this, if (saved) "Saved to LaterBox" else "LaterBox couldn't save this", Toast.LENGTH_SHORT).show()
        finish()
    }
}

/** Shares waiting for the app to put them in the list, oldest first, as a JSON array. */
object Inbox {
    private const val KEY = "items"

    private fun prefs(c: Context) = c.getSharedPreferences("laterbox_inbox", Context.MODE_PRIVATE)

    @Synchronized
    fun read(c: Context): String = prefs(c).getString(KEY, null) ?: "[]"

    @Synchronized
    fun add(c: Context, text: String?, subject: String?): Boolean {
        val all = JSONArray(read(c))
        all.put(JSONObject().put("text", text ?: "").put("subject", subject ?: "").put("at", System.currentTimeMillis()))
        return prefs(c).edit().putString(KEY, all.toString()).commit()
    }

    @Synchronized
    fun dropFirst(c: Context, n: Int) {
        val all = JSONArray(read(c))
        val rest = JSONArray()
        for (i in n until all.length()) rest.put(all.get(i))
        prefs(c).edit().putString(KEY, rest.toString()).commit()
    }
}
