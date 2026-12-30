package com.example

import android.app.AlertDialog
import android.app.Application
import android.content.ClipData
import android.content.ComponentName
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalChooserTest {

  @Test
  fun `infers audio mp4 for m4b even when OS reports octet stream`() {
    assertEquals(
      "audio/mp4",
      ChooserLogic.inferMimeType("audiobook.m4b", "application/octet-stream"),
    )
    assertEquals("audio/mp4", ChooserLogic.inferMimeType("Book.M4B", "*/*"))
    assertEquals("video/x-matroska", ChooserLogic.inferMimeType("clip.mkv", null))
    assertNull(ChooserLogic.inferMimeType("blob.unknownext", "application/octet-stream"))
  }

  @Test
  fun `extracts URI from ACTION_VIEW, ACTION_SEND stream, and ClipData`() {
    val sample = Uri.parse("content://com.android.externalstorage.documents/document/book.m4b")

    assertEquals(sample, ChooserLogic.extractSharedUri(Intent(Intent.ACTION_VIEW, sample)))

    val sendIntent =
      Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, sample)
      }
    assertEquals(sample, ChooserLogic.extractSharedUri(sendIntent))

    val clipIntent =
      Intent(Intent.ACTION_SEND).apply {
        clipData = ClipData.newRawUri("file", sample)
      }
    assertEquals(sample, ChooserLogic.extractSharedUri(clipIntent))
  }

  @Test
  fun `buildOptions uses inferred audio mime and appends original raw mime when distinct`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val options = ChooserLogic.buildOptions(app, "application/octet-stream", "audio/mp4")

    assertEquals(6, options.size)
    assertEquals("audio/mp4", options[0].mimeType)
    assertEquals("video/*", options[1].mimeType)
    assertEquals("image/*", options[2].mimeType)
    assertEquals("text/*", options[3].mimeType)
    assertEquals("*/*", options[4].mimeType)
    assertTrue(options[4].includeAlternates)
    assertEquals("application/octet-stream", options[5].mimeType)
  }

  @Test
  fun `buildChooserIntent attaches read grant, self-exclusion, and alternates for Any file`() {
    val uri = Uri.parse("content://com.android.externalstorage.documents/document/book.m4b")
    val exclude = ComponentName("com.example", UniversalChooserActivity::class.java.name)
    val option = OpenOption("Any file (*/*)", "*/*", includeAlternates = true)

    val chooser = ChooserLogic.buildChooserIntent(uri, option, "book.m4b", exclude)
    assertEquals(Intent.ACTION_CHOOSER, chooser.action)
    assertNotNull(chooser.clipData)
    assertEquals(uri, chooser.clipData!!.getItemAt(0).uri)
    assertTrue((chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    assertEquals(0, chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK)

    val primary = getParcelableCompat(chooser, Intent.EXTRA_INTENT, Intent::class.java)
    assertNotNull(primary)
    assertEquals(Intent.ACTION_VIEW, primary!!.action)
    assertEquals(uri, primary.data)
    assertEquals("*/*", primary.type)
    assertNotNull(primary.clipData)
    assertTrue((primary.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

    val excluded =
      getParcelableArrayCompat(chooser, Intent.EXTRA_EXCLUDE_COMPONENTS, ComponentName::class.java)
    assertNotNull(excluded)
    assertEquals(listOf(exclude), excluded!!.toList())

    val alternates =
      getParcelableArrayCompat(chooser, Intent.EXTRA_ALTERNATE_INTENTS, Intent::class.java)
    assertNotNull(alternates)
    assertEquals(5, alternates!!.size)
    assertEquals(
      listOf("audio/*", "video/*", "image/*", "text/*", "application/*"),
      alternates.map { it.type },
    )
  }

  @Test
  fun `tapping Audio launches ACTION_CHOOSER for result and waits to finish until result returns`() {
    val uri = Uri.parse("content://com.android.externalstorage.documents/document/book.m4b")
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")

    val controller =
      Robolectric.buildActivity(UniversalChooserActivity::class.java, intent).setup()
    val activity = controller.get()

    val dialog: AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()
    assertNotNull(dialog)
    assertTrue(dialog!!.isShowing)

    // Tap item 0 ("Audio")
    dialog.listView.performItemClick(null, 0, 0)
    Shadows.shadowOf(Looper.getMainLooper()).idle()

    val started = Shadows.shadowOf(activity).nextStartedActivityForResult
    assertNotNull(started)
    assertEquals(Intent.ACTION_CHOOSER, started.intent.action)
    val primary = getParcelableCompat(started.intent, Intent.EXTRA_INTENT, Intent::class.java)
    assertEquals("audio/mp4", primary?.type)
    assertEquals(uri, primary?.data)

    // Must stay alive while the system chooser sheet is open so URI grant isn't revoked early.
    assertFalse(activity.isFinishing)

    Shadows.shadowOf(activity).receiveResult(started.intent, android.app.Activity.RESULT_OK, null)
    assertTrue(activity.isFinishing)
  }

  @Test
  fun `shows error dialog and finishes when URI is missing`() {
    val controller =
      Robolectric.buildActivity(UniversalChooserActivity::class.java, Intent(Intent.ACTION_SEND))
        .setup()
    val activity = controller.get()

    assertFalse(activity.isFinishing)
    val dialog: AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()
    assertNotNull(dialog)
    assertEquals(
      activity.getString(R.string.chooser_error_no_uri_title),
      Shadows.shadowOf(dialog).title.toString(),
    )

    dialog!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertTrue(activity.isFinishing)
  }

  private fun <T> getParcelableCompat(intent: Intent, name: String, clazz: Class<T>): T? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      intent.getParcelableExtra(name, clazz)
    } else {
      @Suppress("DEPRECATION", "UNCHECKED_CAST")
      intent.getParcelableExtra(name) as? T
    }
  }

  private fun <T> getParcelableArrayCompat(
    intent: Intent,
    name: String,
    clazz: Class<T>,
  ): Array<T>? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      intent.getParcelableArrayExtra(name, clazz)
    } else {
      @Suppress("DEPRECATION", "UNCHECKED_CAST")
      intent.getParcelableArrayExtra(name) as? Array<T>
    }
  }
}
