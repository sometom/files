package com.example

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Zero-permission, pure core-SDK trampoline that launches Android's built-in
 * DocumentsUI file manager in browser mode and exits immediately.
 */
class MainActivity : Activity() {

  private var errorDialog: AlertDialog? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    if (tryLaunchFileManager()) {
      finish()
      return
    }

    showFailureDialog()
  }

  override fun onDestroy() {
    errorDialog?.dismiss()
    errorDialog = null
    super.onDestroy()
  }

  private fun tryLaunchFileManager(): Boolean {
    for (intent in buildLaunchIntents()) {
      try {
        startActivity(intent)
        return true
      } catch (_: ActivityNotFoundException) {
        // Candidate missing or disabled; continue to next fallback.
      } catch (_: SecurityException) {
        // Candidate blocked by OS/OEM policy; continue to next fallback.
      }
    }
    return false
  }

  private fun showFailureDialog() {
    errorDialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
      .setTitle(R.string.error_dialog_title)
      .setMessage(R.string.error_dialog_message)
      .setPositiveButton(R.string.error_dialog_close) { _, _ -> finish() }
      .setOnCancelListener { finish() }
      .show()
  }

  companion object {
    internal const val GOOGLE_DOCUMENTS_UI = "com.google.android.documentsui"
    internal const val AOSP_DOCUMENTS_UI = "com.android.documentsui"
    internal const val FILES_ACTIVITY_CLASS = "com.android.documentsui.files.FilesActivity"
    internal const val PRIMARY_ROOT_URI_STRING =
      "content://com.android.externalstorage.documents/root/primary"

    internal fun buildLaunchIntents(): List<Intent> {
      val primaryRootUri = Uri.parse(PRIMARY_ROOT_URI_STRING)
      return listOf(
        browserIntent(primaryRootUri, GOOGLE_DOCUMENTS_UI),
        filesActivityIntent(GOOGLE_DOCUMENTS_UI),
        browserIntent(primaryRootUri, AOSP_DOCUMENTS_UI),
        filesActivityIntent(AOSP_DOCUMENTS_UI),
        browserIntent(primaryRootUri, packageName = null),
        Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
      )
    }

    private fun browserIntent(uri: Uri, packageName: String?): Intent {
      return Intent(Intent.ACTION_VIEW, uri).apply {
        if (packageName != null) {
          setPackage(packageName)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    }

    private fun filesActivityIntent(packageName: String): Intent {
      return Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
        component = ComponentName(packageName, FILES_ACTIVITY_CLASS)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    }
  }
}
