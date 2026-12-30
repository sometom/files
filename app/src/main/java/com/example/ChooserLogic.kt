package com.example

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.util.Locale

internal data class OpenOption(
  val label: String,
  val mimeType: String,
  val includeAlternates: Boolean = false,
)

/** Minimal core-SDK helpers for URI extraction, MIME inference, and native chooser intents. */
internal object ChooserLogic {

  private val EXTENSION_MIME_MAP: Map<String, String> =
    mapOf(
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
      "txt" to "text/plain",
      "log" to "text/plain",
      "md" to "text/markdown",
      "csv" to "text/csv",
      "json" to "application/json",
      "xml" to "text/xml",
      "srt" to "text/plain",
      "ass" to "text/plain",
      "vtt" to "text/vtt",
    )

  private val ALTERNATE_MIME_TYPES =
    listOf("audio/*", "video/*", "image/*", "text/*", "application/*")

  fun extractSharedUri(intent: Intent?): Uri? {
    if (intent == null) return null
    if (intent.action == Intent.ACTION_SEND) {
      readStreamExtra(intent)?.let { return it }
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
    val base = displayName?.substringAfterLast('/')?.substringBefore('?')?.substringBefore('#')
    val dot = base?.lastIndexOf('.') ?: -1
    if (base != null && dot > 0 && dot < base.length - 1) {
      val ext = base.substring(dot + 1).lowercase(Locale.ROOT)
      EXTENSION_MIME_MAP[ext]?.let { return it }
    }
    val cleaned = rawMimeType?.trim()?.lowercase(Locale.ROOT)
    return cleaned?.takeIf {
      it.isNotEmpty() && it != "*/*" && it != "application/octet-stream"
    }
  }

  fun buildOptions(
    context: Context,
    rawMimeType: String?,
    inferredMimeType: String?,
  ): List<OpenOption> {
    fun pick(prefix: String, wildcard: String): String =
      if (inferredMimeType != null && inferredMimeType.startsWith(prefix)) {
        inferredMimeType
      } else {
        wildcard
      }

    return buildList {
      add(OpenOption(context.getString(R.string.chooser_type_audio), pick("audio/", "audio/*")))
      add(OpenOption(context.getString(R.string.chooser_type_video), pick("video/", "video/*")))
      add(OpenOption(context.getString(R.string.chooser_type_image), pick("image/", "image/*")))
      add(OpenOption(context.getString(R.string.chooser_type_text), pick("text/", "text/*")))
      add(
        OpenOption(
          label = context.getString(R.string.chooser_type_all),
          mimeType = "*/*",
          includeAlternates = true,
        )
      )
      val raw = rawMimeType?.trim()?.takeIf { it.isNotEmpty() && it != "*/*" }
      if (raw != null) {
        add(OpenOption(context.getString(R.string.chooser_type_original, raw), raw))
      }
    }
  }

  fun buildChooserIntent(
    uri: Uri,
    option: OpenOption,
    title: CharSequence?,
    excludeComponent: ComponentName,
  ): Intent {
    val primary = viewIntent(uri, option.mimeType)
    return Intent.createChooser(primary, title).apply {
      clipData = ClipData.newRawUri(null, uri)
      putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(excludeComponent))
      if (option.includeAlternates) {
        val alternates =
          ALTERNATE_MIME_TYPES.map { mime -> viewIntent(uri, mime) }.toTypedArray()
        putExtra(Intent.EXTRA_ALTERNATE_INTENTS, alternates)
      }
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }

  private fun viewIntent(uri: Uri, mimeType: String): Intent {
    return Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, mimeType)
      clipData = ClipData.newRawUri(null, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }
}
