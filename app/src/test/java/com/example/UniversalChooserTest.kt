package com.example

import android.app.AlertDialog
import android.app.Application
import android.content.ClipData
import android.content.ComponentName
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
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

    val viewIntent = Intent(Intent.ACTION_VIEW, sample)
    assertEquals(sample, ChooserLogic.extractSharedUri(viewIntent))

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
  fun `ALL query prioritizes inferred audio mime and includes mpv while excluding self`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val shadowPm = Shadows.shadowOf(app.packageManager)

    // Register fake mpv matching audio/* only (not application/octet-stream)
    val mpvComponent = ComponentName("is.xyz.mpv", "is.xyz.mpv.MPVActivity")
    val mpvFilter =
      IntentFilter(Intent.ACTION_VIEW).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataScheme("content")
        addDataType("audio/*")
      }
    shadowPm.addActivityIfNotPresent(mpvComponent)
    shadowPm.addIntentFilterForActivity(mpvComponent, mpvFilter)

    // Register self to confirm it is excluded from chooser results
    val selfComponent = ComponentName(app.packageName, UniversalChooserActivity::class.java.name)
    val selfFilter =
      IntentFilter(Intent.ACTION_VIEW).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataScheme("content")
        addDataType("*/*")
      }
    shadowPm.addActivityIfNotPresent(selfComponent)
    shadowPm.addIntentFilterForActivity(selfComponent, selfFilter)

    val uri = Uri.parse("content://com.android.externalstorage.documents/document/book.m4b")
    val results =
      ChooserLogic.queryTargetApps(
        context = app,
        uri = uri,
        rawMimeType = "application/octet-stream",
        inferredMimeType = "audio/mp4",
        category = MimeCategory.ALL,
      )

    assertEquals(1, results.size)
    val mpv = results.first()
    assertEquals("is.xyz.mpv", mpv.packageName)
    assertEquals("audio/mp4", mpv.launchMimeType)
  }

  @Test
  fun `filterTargets matches label, activity label, and package name case-insensitively`() {
    val items =
      listOf(
        AppTarget("is.xyz.mpv", "MPVActivity", "mpv", "Play with mpv", "audio/mp4"),
        AppTarget("org.videolan.vlc", "VideoPlayerActivity", "VLC", "Video Player", "audio/*"),
      )

    assertEquals(2, ChooserLogic.filterTargets(items, "").size)
    assertEquals(listOf("is.xyz.mpv"), ChooserLogic.filterTargets(items, "MPV").map { it.packageName })
    assertEquals(
      listOf("org.videolan.vlc"),
      ChooserLogic.filterTargets(items, "videolan").map { it.packageName },
    )
    assertTrue(ChooserLogic.filterTargets(items, "missing").isEmpty())
  }

  @Test
  fun `buildLaunchIntent preserves URI read grant, explicit component, and normalized mime`() {
    val uri = Uri.parse("content://com.android.externalstorage.documents/document/book.m4b")
    val target = AppTarget("is.xyz.mpv", "is.xyz.mpv.MPVActivity", "mpv", "mpv", "audio/mp4")

    val launch = ChooserLogic.buildLaunchIntent(target, uri)
    assertEquals(Intent.ACTION_VIEW, launch.action)
    assertEquals(ComponentName("is.xyz.mpv", "is.xyz.mpv.MPVActivity"), launch.component)
    assertEquals(uri, launch.data)
    assertEquals("audio/mp4", launch.type)
    assertNotNull(launch.clipData)
    assertEquals(uri, launch.clipData!!.getItemAt(0).uri)
    assertTrue((launch.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    assertTrue((launch.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
  }

  @Test
  fun `UniversalChooserActivity shows error dialog and finishes when URI is missing`() {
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

  @Test
  fun `UniversalChooserActivity shows chooser dialog when launched with valid file URI`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val shadowPm = Shadows.shadowOf(app.packageManager)
    val mpvComponent = ComponentName("is.xyz.mpv", "is.xyz.mpv.MPVActivity")
    val mpvFilter =
      IntentFilter(Intent.ACTION_VIEW).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataScheme("content")
        addDataType("audio/*")
      }
    shadowPm.addActivityIfNotPresent(mpvComponent)
    shadowPm.addIntentFilterForActivity(mpvComponent, mpvFilter)

    val uri = Uri.parse("content://com.android.externalstorage.documents/document/book.m4b")
    val intent =
      Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
    val controller =
      Robolectric.buildActivity(UniversalChooserActivity::class.java, intent).setup()
    val activity = controller.get()

    assertFalse(activity.isFinishing)
    val dialog = ShadowAlertDialog.getLatestAlertDialog()
    assertNotNull(dialog)
    assertTrue(dialog!!.isShowing)

    dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertTrue(activity.isFinishing)
  }
}
