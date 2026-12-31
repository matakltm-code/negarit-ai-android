package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.NegaritApplication
import com.example.engine.ModelRegistryMigrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Reconciles `filesDir/negarit_models/registry.json` immediately after an APK update
 * (`Intent.ACTION_MY_PACKAGE_REPLACED`) so verified ASR/SLM models and paused `.part` downloads
 * are preserved and marked `Reused After Update` before the user even opens the app.
 */
class ModelPackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as? NegaritApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.container.reconcileModelRegistry(ModelRegistryMigrator.TRIGGER_PACKAGE_REPLACED)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
