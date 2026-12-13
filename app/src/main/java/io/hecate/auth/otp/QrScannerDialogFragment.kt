package io.hecate.auth.otp

import android.Manifest
import android.app.Dialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import io.hecate.auth.R
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Looks for a QR code with the camera. No picture is kept.
 * The text of the code is sent as a fragment result under [REQUEST_KEY]:
 * it holds an OTP secret, never log it.
 */
class QrScannerDialogFragment : DialogFragment() {

    private val mAskPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera() else fail(R.string.otp_qr_camera_refused)
    }

    private var mPreview: PreviewView? = null
    private var mAnalysisExecutor: ExecutorService? = null
    private var mCameraProvider: ProcessCameraProvider? = null
    private var mAsked = false
    private val mFound = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mAsked = savedInstanceState?.getBoolean(KEY_ASKED) ?: false
        mAnalysisExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ASKED, mAsked)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val metrics = resources.displayMetrics
        val side = (minOf(metrics.widthPixels, metrics.heightPixels) * 0.6).toInt()
        // A texture view, which draws correctly in a dialog
        val preview = PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            keepScreenOn = true
        }
        mPreview = preview
        val content = FrameLayout(context).apply {
            addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, side))
        }
        return AlertDialog.Builder(context)
            .setTitle(R.string.otp_qr_camera_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .apply {
                window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.FLAG_SECURE)
            }
    }

    override fun onStart() {
        super.onStart()
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else if (!mAsked) {
            mAsked = true
            mAskPermission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        mCameraProvider?.unbindAll()
        mAnalysisExecutor?.shutdown()
        super.onDestroy()
    }

    private fun startCamera() {
        val context = requireContext().applicationContext
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val view = mPreview
            val executor = mAnalysisExecutor
            if (!isAdded || view == null || executor == null || executor.isShutdown)
                return@addListener
            try {
                val provider = future.get()
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(view.surfaceProvider)
                // The default size is too coarse for a dense code on a monitor
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build())
                    .build()
                analysis.setAnalyzer(executor) { analyze(it) }
                val camera = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                    CameraSelector.DEFAULT_BACK_CAMERA
                else CameraSelector.DEFAULT_FRONT_CAMERA
                provider.unbindAll()
                // Stops by itself when the app leaves the screen
                provider.bindToLifecycle(this, camera, preview, analysis)
                mCameraProvider = provider
            } catch (e: Exception) {
                Log.e(TAG, "Unable to start the camera", e)
                fail(R.string.otp_qr_camera_failed)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun analyze(image: ImageProxy) {
        image.use {
            if (mFound.get()) return
            val plane = it.planes[0]
            // The last row may be shorter than the others in the buffer
            val luminance = ByteArray(plane.rowStride * it.height)
            plane.buffer.get(luminance, 0, minOf(plane.buffer.remaining(), luminance.size))
            val text = QrImage.decodeFrame(luminance, plane.rowStride, it.width, it.height)
                ?: return
            if (mFound.compareAndSet(false, true)) {
                context?.let { context ->
                    ContextCompat.getMainExecutor(context).execute { found(text) }
                }
            }
        }
    }

    private fun found(text: String) {
        if (!isAdded) return
        setFragmentResult(REQUEST_KEY, bundleOf(KEY_TEXT to text))
        dismissAllowingStateLoss()
    }

    private fun fail(message: Int) {
        if (!isAdded) return
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        dismissAllowingStateLoss()
    }

    companion object {
        private val TAG = QrScannerDialogFragment::class.java.name
        private const val KEY_ASKED = "KEY_ASKED"

        const val REQUEST_KEY = "io.hecate.auth.QR_SCAN"
        const val KEY_TEXT = "text"
    }
}
