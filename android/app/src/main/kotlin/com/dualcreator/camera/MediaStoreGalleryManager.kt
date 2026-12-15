package com.dualcreator.camera

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GalleryVideoItem(
    val id: Long,
    val uri: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dateAddedMs: Long,
    val thumbnailPath: String?,
    val relativePath: String
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "id" to id,
        "uri" to uri,
        "displayName" to displayName,
        "durationMs" to durationMs,
        "width" to width,
        "height" to height,
        "sizeBytes" to sizeBytes,
        "dateAddedMs" to dateAddedMs,
        "thumbnailPath" to thumbnailPath,
        "relativePath" to relativePath
    )
}

object MediaStoreGalleryManager {
    private const val FOLDER_NAME = "DualCreatorCamera"
    private const val NOTIFICATION_CHANNEL_ID = "dual_creator_saves"
    private const val NOTIFICATION_ID_BASE = 4100

    fun saveVideoToGallery(context: Context, recorded: RecordedFileResult): GalleryVideoItem {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = "DualCreator_$timestamp.mp4"
        val nowMs = System.currentTimeMillis()
        val nowSec = nowMs / 1000L
        val relativePath = "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"

        val savedUri: Uri
        val itemId: Long
        val sizeBytes: Long = recorded.tempFile.length()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Video.Media.DATE_ADDED, nowSec)
                put(MediaStore.Video.Media.DATE_MODIFIED, nowSec)
                put(MediaStore.Video.Media.DATE_TAKEN, nowMs)
                put(MediaStore.Video.Media.DURATION, recorded.durationMs)
                put(MediaStore.Video.Media.WIDTH, recorded.width)
                put(MediaStore.Video.Media.HEIGHT, recorded.height)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Failed to create MediaStore entry for $fileName")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(recorded.tempFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Unable to open MediaStore OutputStream")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publishValues, null, null)
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } finally {
                recorded.tempFile.delete()
            }

            savedUri = uri
            itemId = ContentUris.parseId(uri)
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            val targetDir = File(moviesDir, FOLDER_NAME).apply { mkdirs() }
            val destFile = File(targetDir, fileName)
            FileInputStream(recorded.tempFile).use { input ->
                FileOutputStream(destFile).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            recorded.tempFile.delete()

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.DATA, destFile.absolutePath)
                put(MediaStore.Video.Media.DATE_ADDED, nowSec)
                put(MediaStore.Video.Media.DURATION, recorded.durationMs)
                put(MediaStore.Video.Media.WIDTH, recorded.width)
                put(MediaStore.Video.Media.HEIGHT, recorded.height)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: Uri.fromFile(destFile)

            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            savedUri = uri
            itemId = runCatching { ContentUris.parseId(uri) }.getOrDefault(nowMs)
        }

        val thumbPath = ensureThumbnail(context, itemId, savedUri)
        postSavedNotification(context, fileName, savedUri)

        return GalleryVideoItem(
            id = itemId,
            uri = savedUri.toString(),
            displayName = fileName,
            durationMs = recorded.durationMs,
            width = recorded.width,
            height = recorded.height,
            sizeBytes = sizeBytes,
            dateAddedMs = nowMs,
            thumbnailPath = thumbPath,
            relativePath = relativePath
        )
    }

    fun listGalleryVideos(context: Context): List<GalleryVideoItem> {
        val resolver = context.contentResolver
        val items = mutableListOf<GalleryVideoItem>()

        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            } else {
                add(MediaStore.Video.Media.DATA)
            }
        }.toTypedArray()

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
            selectionArgs = arrayOf("%$FOLDER_NAME%")
        } else {
            selection = "${MediaStore.Video.Media.DATA} LIKE ?"
            selectionArgs = arrayOf("%$FOLDER_NAME%")
        }

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
            val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
            } else {
                cursor.getColumnIndex(MediaStore.Video.Media.DATA)
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                val name = cursor.getString(nameCol) ?: "DualCreator_$id.mp4"
                val duration = cursor.getLong(durCol)
                val width = cursor.getInt(wCol)
                val height = cursor.getInt(hCol)
                val size = cursor.getLong(sizeCol)
                val dateAddedSec = cursor.getLong(dateCol)
                val relPath = if (pathCol >= 0) {
                    cursor.getString(pathCol) ?: "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
                } else {
                    "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
                }

                val thumbPath = ensureThumbnail(context, id, uri)
                items.add(
                    GalleryVideoItem(
                        id = id,
                        uri = uri.toString(),
                        displayName = name,
                        durationMs = duration,
                        width = width,
                        height = height,
                        sizeBytes = size,
                        dateAddedMs = dateAddedSec * 1000L,
                        thumbnailPath = thumbPath,
                        relativePath = relPath
                    )
                )
            }
        }

        return items
    }

    fun deleteGalleryVideo(context: Context, uriString: String): Boolean {
        val uri = Uri.parse(uriString)
        val deleted = runCatching {
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
        if (deleted) {
            runCatching {
                val id = ContentUris.parseId(uri)
                File(File(context.cacheDir, "thumbs"), "thumb_$id.jpg").delete()
            }
        }
        return deleted
    }

    fun shareVideo(context: Context, uriString: String) {
        val uri = Uri.parse(uriString)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Share Dual-Camera Video").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun ensureThumbnail(context: Context, id: Long, uri: Uri): String? {
        val thumbDir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        val thumbFile = File(thumbDir, "thumb_$id.jpg")
        if (thumbFile.exists() && thumbFile.length() > 0L) {
            return thumbFile.absolutePath
        }

        val bitmap: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                context.contentResolver.loadThumbnail(uri, Size(480, 480), null)
            }.getOrNull()
        } else {
            null
        } ?: runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } finally {
                retriever.release()
            }
        }.getOrNull()

        if (bitmap != null) {
            runCatching {
                FileOutputStream(thumbFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                bitmap.recycle()
                return thumbFile.absolutePath
            }
        }
        return null
    }

    private fun postSavedNotification(context: Context, fileName: String, uri: Uri) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Saved Recordings",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when dual-camera recordings are saved to Gallery"
            }
            manager.createNotificationChannel(channel)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, 0, viewIntent, pendingFlags)

        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Video saved successfully")
            .setContentText("Saved to Movies/$FOLDER_NAME/$fileName")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify((NOTIFICATION_ID_BASE + (System.currentTimeMillis() % 1000)).toInt(), notification)
        }
    }
}
