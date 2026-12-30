package com.mytwin.draft

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.mytwin.capture.ReplySender

/**
 * Invisible step that copies a reply the chat app would not accept, then opens that app. It is an
 * activity because Android does not let a notification button's receiver open another app.
 */
class CopyAndOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(TEXT)
        val chatApp = intent.getStringExtra(PACKAGE)
        if (text != null && chatApp != null) {
            val opened = ReplySender.copyAndOpen(this, chatApp, text)
            val message = if (opened) "Reply copied. Paste it in the chat." else "Reply copied, but the chat app couldn't be opened."
            // From Android 13 the system shows what was copied, in the same place.
            if (!opened || Build.VERSION.SDK_INT < 33) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        private const val PACKAGE = "package"
        private const val TEXT = "text"

        fun intent(context: Context, packageName: String, text: String): Intent =
            Intent(context, CopyAndOpenActivity::class.java).putExtra(PACKAGE, packageName).putExtra(TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
