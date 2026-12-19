package com.example.updater

import android.content.Context
import androidx.core.content.FileProvider

/** A class of its own, so that it can't clash with the FileProvider of another library. */
class UpdateFileProvider : FileProvider() {
    companion object {
        /** As in AndroidManifest.xml */
        fun authority(context: Context): String = "${context.packageName}.updater"
    }
}
