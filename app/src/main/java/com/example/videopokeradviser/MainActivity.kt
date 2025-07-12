package com.example.videopokeradviser

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.videopokeradviser.ui.camera.CameraFragment
// OpenCV temporarily removed

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        
        android.util.Log.d("MainActivity", "MainActivity onCreate - setting up camera fragment")
        
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, CameraFragment())
                .commit()
        }
    }
}