package com.twentygx.tgxcode.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.twentygx.tgxcode.ui.theme.Metrics

/**
 * "Scan QR code" for the pairing link the desktop shows under Settings › Connect a
 * phone › Show QR.
 *
 * Google's code scanner rather than CameraX plus ML Kit: the scanner is a screen of
 * Play Services' own, running in Play Services' process, so this app needs no CAMERA
 * permission (and `AndroidManifest.xml` is pointedly without one — declaring it would
 * make the Camera attachment's TakePicture intent demand it of us), no camera
 * lifecycle, no preview UI and no bundled model. The phone this is for is a Google
 * Play device. A phone without Play Services lands in [onFailed], and pasting the
 * link still works.
 *
 * This only reads the text. What it means is [com.twentygx.tgxcode.data.net.PairingInput]'s
 * to say, so a scan and a paste cannot disagree.
 */
@Composable
fun QrScanButton(
    onScanned: (String) -> Unit,
    onFailed: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // The scan outlives this composition's lambdas; the latest ones are what to call.
    val scanned by rememberUpdatedState(onScanned)
    val failed by rememberUpdatedState(onFailed)

    OutlinedButton(
        onClick = {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
            GmsBarcodeScanning.getClient(context, options).startScan()
                // An empty raw value is a code with no text (binary); the parser calls it junk.
                .addOnSuccessListener { scanned(it.rawValue.orEmpty()) }
                // Backing out of the scanner is reported as a cancellation, not a failure:
                // it is not an error and changes nothing, so there is nothing to add here.
                .addOnFailureListener { failed(SCANNER_UNAVAILABLE) }
        },
        modifier = modifier.fillMaxWidth().heightIn(min = Metrics.TouchTarget),
    ) { Text("Scan QR code") }
}

/** Only when the scanner could not open, never for a code that was merely the wrong one. */
const val SCANNER_UNAVAILABLE =
    "Couldn't open the QR scanner. It needs Google Play services; you can still paste the link."
