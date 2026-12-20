package com.github.gbandszxc.yuuka.browser

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageButton
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.github.gbandszxc.yuuka.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.client.android.Intents
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class YuukaQrCaptureActivity : CaptureActivity() {
    private lateinit var scannerView: DecoratedBarcodeView
    private lateinit var torchButton: ImageButton
    private val decoder: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var torchEnabled = false

    override fun initializeContent(): DecoratedBarcodeView {
        setContentView(R.layout.activity_qr_capture)
        scannerView = findViewById(R.id.zxing_barcode_scanner)
        torchButton = findViewById(R.id.qr_torch)

        scannerView.setTorchListener(object : DecoratedBarcodeView.TorchListener {
            override fun onTorchOn() {
                torchEnabled = true
                torchButton.setImageResource(R.drawable.ic_flash_on)
                torchButton.contentDescription = getString(R.string.scan_flash_off)
            }

            override fun onTorchOff() {
                torchEnabled = false
                torchButton.setImageResource(R.drawable.ic_flash_off)
                torchButton.contentDescription = getString(R.string.scan_flash_on)
            }
        })
        torchButton.setOnClickListener {
            if (torchEnabled) scannerView.setTorchOff() else scannerView.setTorchOn()
        }
        findViewById<View>(R.id.qr_gallery).setOnClickListener { openGallery() }
        findViewById<View>(R.id.qr_close).setOnClickListener { finish() }
        scannerView.setStatusText(getString(R.string.scan_qr_prompt))
        window.statusBarColor = ContextCompat.getColor(this, android.R.color.black)
        window.navigationBarColor = ContextCompat.getColor(this, android.R.color.black)
        window.decorView.systemUiVisibility = 0
        return scannerView
    }

    private fun openGallery() {
        startActivityForResult(
            Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            },
            GALLERY_REQUEST,
        )
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != GALLERY_REQUEST || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        scannerView.pause()
        decodeFromGallery(uri)
    }

    private fun decodeFromGallery(uri: Uri) {
        decoder.execute {
            val text = runCatching { decode(uri) }.getOrNull()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (text.isNullOrBlank()) {
                    Toast.makeText(this, R.string.scan_gallery_not_found, Toast.LENGTH_SHORT).show()
                    scannerView.resume()
                } else {
                    setResult(
                        Activity.RESULT_OK,
                        Intent().putExtra(Intents.Scan.RESULT, text)
                            .putExtra(Intents.Scan.RESULT_FORMAT, BarcodeFormat.QR_CODE.toString()),
                    )
                    finish()
                }
            }
        }
    }

    private fun decode(uri: Uri): String? {
        val source = ImageDecoder.createSource(contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val maxDimension = maxOf(info.size.width, info.size.height)
            if (maxDimension > MAX_IMAGE_DIMENSION) {
                val scale = MAX_IMAGE_DIMENSION.toFloat() / maxDimension
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            val reader = MultiFormatReader()
            val hints = mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            )
            runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text }.getOrNull()
        } finally {
            bitmap.recycle()
        }
    }

    override fun onDestroy() {
        decoder.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        scannerView.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)

    private companion object {
        const val GALLERY_REQUEST = 8101
        const val MAX_IMAGE_DIMENSION = 1024
    }
}

private fun Bitmap.withBitmap(block: (Bitmap) -> String?): String? = try {
    block(this)
} finally {
    if (!isRecycled) recycle()
}
