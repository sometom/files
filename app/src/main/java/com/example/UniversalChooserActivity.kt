package com.example

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/**
 * Tiny zero-permission type picker shown from "Open with" and "Share".
 * Uses Android's native dark AlertDialog.setItems list and hands off directly
 * to the OS Intent.createChooser sheet so text contrast and theming are native.
 */
class UniversalChooserActivity : Activity() {

  private var dialog: AlertDialog? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val uri = ChooserLogic.extractSharedUri(intent)
    if (uri == null) {
      showMissingUriDialog()
      return
    }

    val displayName =
      ChooserLogic.queryDisplayName(this, uri) ?: getString(R.string.chooser_unknown_file)
    val rawMime = ChooserLogic.resolveRawMimeType(this, intent, uri)
    val inferredMime = ChooserLogic.inferMimeType(displayName, rawMime)
    val options = ChooserLogic.buildOptions(this, rawMime, inferredMime)
    val labels = options.map { it.label }.toTypedArray()

    dialog =
      AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle(displayName)
        .setItems(labels) { _, which ->
          openSystemChooser(uri, options[which], displayName)
        }
        .setNegativeButton(R.string.chooser_cancel) { _, _ -> finish() }
        .setOnCancelListener { finish() }
        .show()
  }

  override fun onDestroy() {
    dialog?.dismiss()
    dialog = null
    super.onDestroy()
  }

  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == REQUEST_CHOOSER) {
      finish()
    }
  }

  private fun openSystemChooser(uri: Uri, option: OpenOption, title: String) {
    val chooser =
      ChooserLogic.buildChooserIntent(
        uri = uri,
        option = option,
        title = title,
        excludeComponent = ComponentName(this, UniversalChooserActivity::class.java),
      )
    try {
      @Suppress("DEPRECATION")
      startActivityForResult(chooser, REQUEST_CHOOSER)
    } catch (_: ActivityNotFoundException) {
      Toast.makeText(this, R.string.chooser_error_no_apps, Toast.LENGTH_SHORT).show()
      finish()
    } catch (_: SecurityException) {
      Toast.makeText(this, R.string.chooser_error_no_apps, Toast.LENGTH_SHORT).show()
      finish()
    }
  }

  private fun showMissingUriDialog() {
    dialog =
      AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle(R.string.chooser_error_no_uri_title)
        .setMessage(R.string.chooser_error_no_uri_message)
        .setPositiveButton(R.string.error_dialog_close) { _, _ -> finish() }
        .setOnCancelListener { finish() }
        .show()
  }

  private companion object {
    const val REQUEST_CHOOSER = 1001
  }
}
