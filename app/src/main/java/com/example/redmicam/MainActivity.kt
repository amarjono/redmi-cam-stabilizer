package com.example.redmicam

import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        val hasGyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null

        val tv = TextView(this).apply {
            text = "RedmiCam Ready\nGyroscope: ${if (hasGyro) "ADA" else "TIDAK ADA"}"
            textSize = 20f
            setPadding(48, 96, 48, 48)
        }
        setContentView(tv)
    }
}
