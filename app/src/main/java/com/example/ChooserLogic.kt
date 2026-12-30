package com.example

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.util.Locale

internal enum class MimeCategory(val labelRes: Int) {
  ALL(R.string.chooser_category_all),
  AUDIO(R.string.chooser_category_audio),
  VIDEO(R.string.chooser_category_video),
  IMAGE(R.string.chooser_category_image),
  TEXT(R.string.chooser_category_text),
  RAW(R.string.chooser_category_raw),
}

internal data class AppTarget(
  val packageName: String,
  val activityName: String,
  val label: String,
  val activityLabel: String,
  val launchMimeType: String,
  val showSubtitle: Boolean = false,
  val loadIcon: (() -> Drawable?)? = null,
) {
  val key: String
    get() = "$packageName/$activityName"
}

/** Pure core-SDK helpers for URI extraction, MIME inference, app discovery, and hand-off. */
internal object ChooserLogic {

  private val EXTENSION_MIME_MAP: Map<String, String> =
    mapOf(
      // Audio & audiobooks
      "m4b" to "audio/mp4",
      "m4a" to "audio/mp4",
      "m4p" to "audio/mp4",
      "mp3" to "audio/mpeg",
      "flac" to "audio/flac",
      "opus" to "audio/opus",
      "ogg" to "audio/ogg",
      "oga" to "audio/ogg",
      "wav" to "audio/wav",
      "aac" to "audio/aac",
      "mka" to "audio/x-matroska",
      "wma" to "audio/x-ms-wma",
      "amr" to "audio/amr",
      "aif" to "audio/aiff",
      "aiff" to "audio/aiff",
      "mid" to "audio/midi",
      "midi" to "audio/midi",
      // Video
      "mp4" to "video/mp4",
      "m4v" to "video/mp4",
      "mkv" to "video/x-matroska",
      "webm" to "video/webm",
      "avi" to "video/x-msvideo",
      "mov" to "video/quicktime",
      "ts" to "video/mp2t",
      "m2ts" to "video/mp2t",
      "flv" to "video/x-flv",
      "wmv" to "video/x-ms-wmv",
      "3gp" to "video/3gpp",
      // Image
      "jpg" to "image/jpeg",
      "jpeg" to "image/jpeg",
      "png" to "image/png",
      "webp" to "image/webp",
      "gif" to "image/gif",
      "bmp" to "image/bmp",
      "heic" to "image/heif",
      "heif" to "image/heif",
      "avif" to "image/avif",
      "svg" to "image/svg+xml",
      // Text & subtitles
      "txt" to "text/plain",
      "log" to "text/plain",
      "md" to "text/markdown",
      "csv" to "text/csv",
      "json" to "application/json",
      "xml" to "text/xml",
      "yaml" to "text/plain",
      "yml" to "text/plain",
      "ini" to "text/plain",
      "srt" to "text/plain",
      "ass" to "text/plain",
      "vtt" to "text/vtt",
      "sub" to "text/plain",
      // Common documents & archives
      "pdf" to "application/pdf",
      "epub" to "application/epub+zip",
      "zip" to "application/zip",
    )

  fun extractSharedUri(intent: Intent?): Uri? {
    if (intent == null) return null
    val action = intent.action
    if (action == Intent.ACTION_SEND) {
      val streamUri = readStreamExtra(intent)
      if (streamUri != null) return streamUri
    }
    intent.data?.let { return it }
    val clip = intent.clipData
    if (clip != null && clip.itemCount > 0) {
      clip.getItemAt(0).uri?.let { return it }
    }
    return readStreamExtra(intent)
  }

  private fun readStreamExtra(intent: Intent): Uri? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
      @Suppress("DEPRECATION")
      intent.getParcelableExtra(Intent.EXTRA_STREAM)
    }
  }

  fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
      context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
          if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
          } else {
            null
          }
        }
    } catch (_: SecurityException) {
      null
    } catch (_: IllegalArgumentException) {
      null
    } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
  }

  fun resolveRawMimeType(context: Context, intent: Intent, uri: Uri): String? {
    intent.type?.takeIf { it.isNotBlank() }?.let { return it }
    return try {
      context.contentResolver.getType(uri)?.takeIf { it.isNotBlank() }
    } catch (_: SecurityException) {
      null
    } catch (_: IllegalArgumentException) {
      null
    }
  }

  fun inferMimeType(displayName: String?, rawMimeType: String?): String? {
    val ext = extractExtension(displayName)
    if (ext != null) {
      EXTENSION_MIME_MAP[ext]?.let { return it }
    }
    val cleaned = rawMimeType?.trim()?.lowercase(Locale.ROOT)
    return cleaned?.takeIf {
      it.isNotEmpty() && it != "*/*" && it != "application/octet-stream"
    }
  }

  internal fun extractExtension(displayName: String?): String? {
    val base = displayName?.substringAfterLast('/')?.substringBefore('?')?.substringBefore('#')
      ?: return null
    val dot = base.lastIndexOf('.')
    if (dot <= 0 || dot == base.length - 1) return null
    return base.substring(dot + 1).lowercase(Locale.ROOT)
  }

  fun buildQueryMimeTypes(
    category: MimeCategory,
    rawMimeType: String?,
    inferredMimeType: String?,
  ): List<String> {
    val normalizedRaw = rawMimeType?.takeIf { it.isNotBlank() }
    val normalizedInferred = inferredMimeType?.takeIf { it.isNotBlank() }
    return when (category) {
      MimeCategory.ALL -> {
        buildList {
          normalizedInferred?.let { add(it) }
          normalizedRaw?.let { add(it) }
          add("audio/*")
          add("video/*")
          add("image/*")
          add("text/*")
          add("application/*")
          add("*/*")
        }.distinct()
      }
      MimeCategory.AUDIO -> categoryCandidates("audio/", "audio/*", normalizedInferred)
      MimeCategory.VIDEO -> categoryCandidates("video/", "video/*", normalizedInferred)
      MimeCategory.IMAGE -> categoryCandidates("image/", "image/*", normalizedInferred)
      MimeCategory.TEXT -> categoryCandidates("text/", "text/*", normalizedInferred)
      MimeCategory.RAW -> listOf(normalizedRaw ?: "*/*")
    }
  }

  private fun categoryCandidates(
    prefix: String,
    wildcard: String,
    inferredMimeType: String?,
  ): List<String> {
    return buildList {
      if (inferredMimeType != null && inferredMimeType.startsWith(prefix)) {
        add(inferredMimeType)
      }
      add(wildcard)
    }.distinct()
  }

  fun queryTargetApps(
    context: Context,
    uri: Uri,
    rawMimeType: String?,
    inferredMimeType: String?,
    category: MimeCategory,
  ): List<AppTarget> {
    val pm = context.packageManager
    val selfPackage = context.packageName
    val mimeCandidates = buildQueryMimeTypes(category, rawMimeType, inferredMimeType)
    val byKey = LinkedHashMap<String, AppTarget>()

    for (mime in mimeCandidates) {
      val probe = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
      val resolved = queryActivitiesCompat(pm, probe)
      for (info in resolved) {
        val activityInfo = info.activityInfo ?: continue
        if (activityInfo.packageName == selfPackage) continue
        val key = "${activityInfo.packageName}/${activityInfo.name}"
        if (byKey.containsKey(key)) continue

        val appLabel = safeAppLabel(pm, info)
        val activityLabel = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: appLabel
        byKey[key] =
          AppTarget(
            packageName = activityInfo.packageName,
            activityName = activityInfo.name,
            label = appLabel,
            activityLabel = activityLabel,
            launchMimeType = mime,
            loadIcon = { info.loadIcon(pm) },
          )
      }
    }

    val packageCounts = byKey.values.groupingBy { it.packageName }.eachCount()
    return byKey.values
      .map { target ->
        target.copy(showSubtitle = (packageCounts[target.packageName] ?: 0) > 1)
      }
      .sortedWith(
        compareBy<AppTarget> { it.label.lowercase(Locale.ROOT) }
          .thenBy { it.activityLabel.lowercase(Locale.ROOT) }
          .thenBy { it.packageName }
      )
  }

  private fun queryActivitiesCompat(pm: PackageManager, intent: Intent): List<ResolveInfo> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
      @Suppress("DEPRECATION")
      pm.queryIntentActivities(intent, 0)
    }
  }

  private fun safeAppLabel(pm: PackageManager, info: ResolveInfo): String {
    val appInfo = info.activityInfo?.applicationInfo
    val fromApp = appInfo?.let { pm.getApplicationLabel(it)?.toString() }?.takeIf { it.isNotBlank() }
    val fromResolve = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
    return fromApp ?: fromResolve ?: info.activityInfo.packageName
  }

  fun filterTargets(targets: List<AppTarget>, query: String): List<AppTarget> {
    val needle = query.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return targets
    return targets.filter { target ->
      target.label.lowercase(Locale.ROOT).contains(needle) ||
        target.activityLabel.lowercase(Locale.ROOT).contains(needle) ||
        target.packageName.lowercase(Locale.ROOT).contains(needle)
    }
  }

  fun buildLaunchIntent(target: AppTarget, uri: Uri): Intent {
    return Intent(Intent.ACTION_VIEW).apply {
      component = ComponentName(target.packageName, target.activityName)
      setDataAndType(uri, target.launchMimeType)
      clipData = ClipData.newRawUri(null, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }
}
