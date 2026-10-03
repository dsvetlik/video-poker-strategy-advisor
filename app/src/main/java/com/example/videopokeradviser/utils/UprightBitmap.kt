package com.example.videopokeradviser.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.InputStream

/**
 * Decodes photos with their EXIF rotation applied.
 *
 * The camera sensor always writes a landscape frame and records how the phone was held in
 * EXIF rather than rotating the pixels. `BitmapFactory.decode*` ignores that tag, so a photo
 * taken in portrait arrives with the scene lying on its side.
 *
 * That matters because recognition reads the whole frame: on a sideways screen the model
 * reports the hand in reverse order and misreads suits - and does so with full confidence,
 * so nothing flags it for review. Measured on a real capture, the sideways frame returned
 * the hand exactly reversed on every attempt, while the same frame rotated upright was
 * correct on every attempt.
 */
object UprightBitmap {

    private const val TAG = "UprightBitmap"

    fun fromFile(path: String): Bitmap? {
        val bitmap = BitmapFactory.decodeFile(path) ?: return null
        return try {
            applyOrientation(bitmap, ExifInterface(path).rotationDegrees)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read EXIF from $path; using the image as stored", e)
            bitmap
        }
    }

    fun fromUri(context: Context, uri: Uri): Bitmap? {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream: InputStream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null

        return try {
            val degrees = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).rotationDegrees
            } ?: 0
            applyOrientation(bitmap, degrees)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read EXIF from $uri; using the image as stored", e)
            bitmap
        }
    }

    private fun applyOrientation(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap

        Log.d(TAG, "Rotating photo ${degrees}° so the screen is upright")
        val rotated = Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            Matrix().apply { postRotate(degrees.toFloat()) },
            true
        )
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
