package com.example

import android.app.AlertDialog
import android.app.Application
import android.app.DownloadManager
import android.content.ComponentName
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import android.os.PatternMatcher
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
class ExampleRobolectricTest {

  @Test
  fun `app name is files and manifest requests zero permissions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("files", context.getString(R.string.app_name))

    val packageInfo =
      context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
    assertTrue(
      "Expected zero requested permissions",
      packageInfo.requestedPermissions.isNullOrEmpty(),
    )
  }

  @Test
  fun `launch intents follow exact priority order`() {
    val intents = MainActivity.buildLaunchIntents()
    assertEquals(6, intents.size)

    // 1. Google DocumentsUI browser URI
    assertEquals(Intent.ACTION_VIEW, intents[0].action)
    assertEquals(MainActivity.PRIMARY_ROOT_URI_STRING, intents[0].dataString)
    assertEquals(MainActivity.GOOGLE_DOCUMENTS_UI, intents[0].`package`)

    // 2. Google DocumentsUI FilesActivity
    assertEquals(Intent.ACTION_MAIN, intents[1].action)
    assertEquals(
      ComponentName(MainActivity.GOOGLE_DOCUMENTS_UI, MainActivity.FILES_ACTIVITY_CLASS),
      intents[1].component,
    )

    // 3. AOSP DocumentsUI browser URI
    assertEquals(Intent.ACTION_VIEW, intents[2].action)
    assertEquals(MainActivity.PRIMARY_ROOT_URI_STRING, intents[2].dataString)
    assertEquals(MainActivity.AOSP_DOCUMENTS_UI, intents[2].`package`)

    // 4. AOSP DocumentsUI FilesActivity
    assertEquals(Intent.ACTION_MAIN, intents[3].action)
    assertEquals(
      ComponentName(MainActivity.AOSP_DOCUMENTS_UI, MainActivity.FILES_ACTIVITY_CLASS),
      intents[3].component,
    )

    // 5. Generic external storage root browser URI
    assertEquals(Intent.ACTION_VIEW, intents[4].action)
    assertEquals(MainActivity.PRIMARY_ROOT_URI_STRING, intents[4].dataString)
    assertNull(intents[4].`package`)

    // 6. Downloads fallback
    assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, intents[5].action)

    intents.forEach { intent ->
      assertTrue(
        "Every launch intent must set FLAG_ACTIVITY_NEW_TASK",
        (intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0,
      )
    }
  }

  @Test
  fun `launches Google DocumentsUI browser intent first and finishes immediately`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val shadowPm = Shadows.shadowOf(app.packageManager)
    val component = ComponentName(MainActivity.GOOGLE_DOCUMENTS_UI, "com.example.FakeFiles")
    val filter =
      IntentFilter(Intent.ACTION_VIEW).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataScheme("content")
        addDataAuthority("com.android.externalstorage.documents", null)
        addDataPath("/root/primary", PatternMatcher.PATTERN_LITERAL)
      }
    shadowPm.addActivityIfNotPresent(component)
    shadowPm.addIntentFilterForActivity(component, filter)
    Shadows.shadowOf(app).checkActivities(true)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    val launched = Shadows.shadowOf(activity).nextStartedActivity
    assertNotNull(launched)
    assertEquals(Intent.ACTION_VIEW, launched.action)
    assertEquals(Uri.parse(MainActivity.PRIMARY_ROOT_URI_STRING), launched.data)
    assertEquals(MainActivity.GOOGLE_DOCUMENTS_UI, launched.`package`)
    assertTrue(activity.isFinishing)
    assertNull(ShadowAlertDialog.getLatestAlertDialog())
  }

  @Test
  fun `falls back to Downloads when DocumentsUI variants are missing`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val shadowPm = Shadows.shadowOf(app.packageManager)
    val downloadsComponent = ComponentName("com.android.downloads", "com.android.downloads.Ui")
    val filter =
      IntentFilter(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
      }
    shadowPm.addActivityIfNotPresent(downloadsComponent)
    shadowPm.addIntentFilterForActivity(downloadsComponent, filter)
    Shadows.shadowOf(app).checkActivities(true)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    val launched = Shadows.shadowOf(activity).nextStartedActivity
    assertNotNull(launched)
    assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, launched.action)
    assertTrue(activity.isFinishing)
    assertNull(ShadowAlertDialog.getLatestAlertDialog())
  }

  @Test
  fun `shows error dialog and finishes on close when all launch intents fail`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    Shadows.shadowOf(app).checkActivities(true)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    assertFalse(activity.isFinishing)
    val dialog: AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()
    assertNotNull(dialog)
    assertTrue(dialog!!.isShowing)

    val shadowDialog = Shadows.shadowOf(dialog)
    assertEquals(app.getString(R.string.error_dialog_title), shadowDialog.title.toString())
    assertEquals(app.getString(R.string.error_dialog_message), shadowDialog.message.toString())

    dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertTrue(activity.isFinishing)
  }

  @Test
  fun `canceling error dialog finishes activity`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    Shadows.shadowOf(app).checkActivities(true)

    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    val dialog: AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()
    assertNotNull(dialog)
    dialog!!.cancel()
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertTrue(activity.isFinishing)
  }
}
