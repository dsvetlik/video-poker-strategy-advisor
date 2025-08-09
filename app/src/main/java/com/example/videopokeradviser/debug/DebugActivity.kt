package com.example.videopokeradviser.debug

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.example.videopokeradviser.recognition.LearningTemplateRecognizer
import org.opencv.android.OpenCVLoader

/**
 * Debug activity that can be triggered via ADB for testing purposes
 */
class DebugActivity : Activity() {
    
    companion object {
        private const val TAG = "DebugActivity"
        private const val ACTION_CLEAR_TEMPLATES = "clear_templates"
        private const val ACTION_CLEAR_MACHINE_TEMPLATES = "clear_machine_templates"
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize OpenCV
        if (!OpenCVLoader.initDebug()) {
            Log.e(TAG, "Unable to load OpenCV!")
            finish()
            return
        } else {
            Log.d(TAG, "OpenCV loaded successfully in DebugActivity")
        }
        
        val action = intent.getStringExtra("action")
        val machineType = intent.getStringExtra("machine_type")
        
        Log.d(TAG, "Debug action requested: $action")
        
        when (action) {
            ACTION_CLEAR_TEMPLATES -> {
                clearAllTemplates()
            }
            ACTION_CLEAR_MACHINE_TEMPLATES -> {
                if (machineType != null) {
                    clearMachineTemplates(machineType)
                } else {
                    Log.e(TAG, "Machine type required for clear_machine_templates action")
                }
            }
            else -> {
                Log.e(TAG, "Unknown debug action: $action")
            }
        }
        
        // Finish immediately after executing the debug action
        finish()
    }
    
    private fun clearAllTemplates() {
        Log.d(TAG, "Clearing all learned templates via ADB...")
        
        val recognizer = LearningTemplateRecognizer(this)
        val success = recognizer.clearAllLearnedTemplates()
        
        if (success) {
            Log.i(TAG, "SUCCESS: All learned templates cleared via ADB")
        } else {
            Log.e(TAG, "FAILED: Could not clear learned templates via ADB")
        }
    }
    
    private fun clearMachineTemplates(machineType: String) {
        Log.d(TAG, "Clearing learned templates for machine: $machineType via ADB...")
        
        val recognizer = LearningTemplateRecognizer(this)
        val success = recognizer.clearLearnedTemplatesForMachine(machineType)
        
        if (success) {
            Log.i(TAG, "SUCCESS: Cleared templates for machine $machineType via ADB")
        } else {
            Log.e(TAG, "FAILED: Could not clear templates for machine $machineType via ADB")
        }
    }
}