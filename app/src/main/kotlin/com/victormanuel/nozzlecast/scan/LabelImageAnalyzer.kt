package com.victormanuel.nozzlecast.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.victormanuel.nozzlecast.core.scan.FilamentLabelReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object LabelImageAnalyzer {
    private val barcodeScanner by lazy { BarcodeScanning.getClient() }
    private val textRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun analyzeBitmap(bitmap: Bitmap): FilamentLabelReader.Reading = coroutineScope {
        val image = InputImage.fromBitmap(bitmap, 0)
        val barcodesDeferred = async(Dispatchers.Default) {
            runCatching {
                barcodeScanner.process(image).awaitTask().mapNotNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
            }.getOrDefault(emptyList())
        }
        val textDeferred = async(Dispatchers.Default) {
            runCatching {
                val visionText = textRecognizer.process(image).awaitTask()
                visionText.textBlocks
                    .sortedBy { it.boundingBox?.top ?: 0 }
                    .joinToString("\n") { it.text }
            }.getOrDefault("")
        }
        FilamentLabelReader.Reading(
            text = textDeferred.await(),
            barcodes = barcodesDeferred.await(),
        )
    }

    suspend fun analyzeUri(context: Context, uri: Uri): FilamentLabelReader.Reading? {
        val bitmap = decodeScaledBitmap(context, uri, maxSizePx = 2048) ?: return null
        return analyzeBitmap(bitmap)
    }

    private suspend fun decodeScaledBitmap(context: Context, uri: Uri, maxSizePx: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    val longest = maxOf(w, h)
                    if (longest > maxSizePx) {
                        val scale = maxSizePx.toFloat() / longest.toFloat()
                        decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                    }
                    decoder.isMutableRequired = false
                }
            }.getOrNull() ?: if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                runCatching { MediaStore.Images.Media.getBitmap(context.contentResolver, uri) }.getOrNull()
            } else {
                null
            }
        }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { error ->
        if (cont.isActive) cont.resumeWithException(error)
    }
    addOnCanceledListener {
        cont.cancel()
    }
}
