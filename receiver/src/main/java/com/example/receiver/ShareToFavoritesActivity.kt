package com.example.receiver

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * "Add to favorites" in Android's Share menu: saves the shared link (a place, a route, a web page) in
 * the favorites. Nothing shows but a message, over the app it was shared from.
 */
class ShareToFavoritesActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Some apps share a styled text, which getStringExtra would miss
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString().orEmpty()
        val link = if (intent.action == Intent.ACTION_SEND) SharedLink.parse(text, subject) else null
        if (link == null) {
            Toast.makeText(this, R.string.nothing_to_save, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        lifecycleScope.launch {
            val isAdded = FavoritesRepository(applicationContext).add(link.title, link.url)
            Toast.makeText(
                applicationContext,
                if (isAdded) R.string.added_to_favorites else R.string.already_in_favorites,
                Toast.LENGTH_SHORT,
            ).show()
            finish()
        }
    }
}
