package com.whatsapp

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView

/** A made-up chat: theirs on the left, ours on the right with delivery ticks. */
class FakeChatActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 200, 24, 24)
        }
        column.addView(label(R.id.conversation_contact_name, "Asha Test"))
        column.addView(bubble("Dinner on Friday?", mine = false))
        column.addView(bubble("Yes! 6pm works", mine = true))
        column.addView(bubble("ok", mine = false))
        column.addView(bubble("ok", mine = true))
        column.addView(EditText(this).apply { id = R.id.entry; setText("half-typed secret") })
        setContentView(column)
    }

    private fun label(viewId: Int, value: String) = TextView(this).apply { id = viewId; text = value; textSize = 18f }

    private fun bubble(message: String, mine: Boolean) = LinearLayout(this).apply {
        layoutParams = LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            topMargin = 24
        }
        // Real containers in the accessibility tree need a reason to be kept.
        isClickable = true
        addView(label(R.id.message_text, message))
        addView(label(R.id.date, " 10:30"))
        if (mine) addView(label(R.id.status, " vv").apply { contentDescription = "Read" })
    }
}
