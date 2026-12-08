package dev.kbd.ime

import android.Manifest
import android.app.Activity
import android.os.Bundle

/** Прозрачная активность: запрашивает RECORD_AUDIO и сразу закрывается. IME сама диалог показать не может. */
class MicPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) { finish() }
}
