package com.example.redmicam

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import com.example.redmicam.databinding.ActivityMainBinding
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sensorManager: SensorManager
    private var gyroSensor: Sensor? = null

    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    private var isLoggingGyro = false
    private var gyroWriter: FileWriter? = null
    private var gyroSampleCount = 0

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val cameraOk = grants[Manifest.permission.CAMERA] == true
        if (cameraOk) {
            startCamera()
        } else {
            binding.tvStatus.text = "Izin kamera ditolak"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        binding.tvStatus.text = if (gyroSensor != null) "Gyro: ADA | Siap" else "Gyro: TIDAK ADA"

        binding.btnRecord.setOnClickListener {
            if (activeRecording != null) {
                stopRecording()
            } else {
                startRecording()
            }
        }

        checkAndRequestPermissions()
    }

    private fun checkAndRequestPermissions() {
        val needed = mutableListOf(Manifest.permission.CAMERA)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }

        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startCamera()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }

            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.FHD))
                .build()
            videoCapture = VideoCapture.withOutput(recorder)

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    videoCapture
                )
            } catch (e: Exception) {
                binding.tvStatus.text = "Gagal buka kamera: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startRecording() {
        val capture = videoCapture ?: return
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

        startGyroLog(stamp)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "RedmiCam_$stamp")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/RedmiCam")
            }
        }

        val outputOptions = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        var pending = capture.output.prepareRecording(this, outputOptions)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            pending = pending.withAudioEnabled()
        }

        activeRecording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    binding.btnRecord.text = "STOP"
                    binding.tvStatus.text = "Merekam... (Gyro aktif)"
                }
                is VideoRecordEvent.Finalize -> {
                    stopGyroLog()
                    activeRecording = null
                    binding.btnRecord.text = "REKAM"
                    val msg = if (event.hasError()) {
                        "Error rekam: ${event.error}"
                    } else {
                        "Tersimpan! Sampel gyro: $gyroSampleCount"
                    }
                    binding.tvStatus.text = msg
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun stopRecording() {
        activeRecording?.stop()
    }

    private fun startGyroLog(stamp: String) {
        val sensor = gyroSensor ?: return
        val dir = File(
            getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
            "RedmiCam"
        )
        if (!dir.exists()) dir.mkdirs()

        val file = File(dir, "gyro_$stamp.csv")
        gyroWriter = FileWriter(file).apply {
            append("timestamp_ns,x,y,z\n")
        }
        gyroSampleCount = 0
        isLoggingGyro = true
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopGyroLog() {
        isLoggingGyro = false
        sensorManager.unregisterListener(this)
        try {
            gyroWriter?.flush()
            gyroWriter?.close()
        } catch (_: Exception) {
        }
        gyroWriter = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isLoggingGyro || event?.sensor?.type != Sensor.TYPE_GYROSCOPE) return
        val writer = gyroWriter ?: return
        val x = event.values.getOrElse(0) { 0f }
        val y = event.values.getOrElse(1) { 0f }
        val z = event.values.getOrElse(2) { 0f }
        try {
            writer.append("${event.timestamp},$x,$y,$z\n")
            gyroSampleCount++
        } catch (_: Exception) {
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        stopGyroLog()
        super.onDestroy()
    }
}
