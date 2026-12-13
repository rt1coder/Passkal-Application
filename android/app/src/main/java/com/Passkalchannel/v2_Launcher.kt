// Launcher for Sketchware: the "Launcher Activity" box turns "passkal" into PasskalActivity.
// It opens the login screen straight away, with no animation, and closes itself.
package com.Passkalchannel

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class PasskalActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        Watch.install(this)
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, V2LoginActivity::class.java))
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
