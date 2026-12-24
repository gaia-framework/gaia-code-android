package com.gaiaframework.code.android

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import com.gaiaframework.code.CodeHandoff
import kotlinx.coroutines.flow.MutableStateFlow

/** Only a signature-protected caller can leave a hint. MainActivity ignores incoming extras. */
class HandoffActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (savedInstanceState != null || intent.action != CodeHandoff.ACTION) return
            val source = callingPackage ?: return
            if (packageManager.checkSignatures(packageName, source) != PackageManager.SIGNATURE_MATCH) return
            val hint =
                CodeHandoff.parse(
                    intent.getStringExtra(CodeHandoff.SESSION),
                    intent.getStringExtra(CodeHandoff.BINDING),
                ) ?: return
            PendingHandoff.inbox.value = PendingHandoff(hint)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            setResult(RESULT_OK)
        } finally {
            finish()
        }
    }
}

internal class PendingHandoff(
    val route: CodeHandoff,
) {
    private val expires = SystemClock.elapsedRealtime() + 180_000
    val remaining get() = expires - SystemClock.elapsedRealtime()

    companion object {
        val inbox = MutableStateFlow<PendingHandoff?>(null)
    }
}
