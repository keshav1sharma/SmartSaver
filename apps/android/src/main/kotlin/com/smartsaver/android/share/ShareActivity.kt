package com.smartsaver.android.share

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.smartsaver.android.MainActivity

class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedText = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }

        val parsed = ShareTitleParser.parse(
            sharedText = sharedText,
            referrerUri = referrer?.toString(),
        )

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (parsed != null) {
                putExtra(ShareTitleParser.EXTRA_SHARED_QUERY, parsed.query)
                parsed.sourcePlatform?.let { platform ->
                    putExtra(ShareTitleParser.EXTRA_SOURCE_PLATFORM, platform.wireName)
                }
            }
        }
        startActivity(launchIntent)
        finish()
    }
}
