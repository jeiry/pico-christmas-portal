package com.christmasportal.snowdoor.platform

import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

internal const val SPACE = "com.picovr.permission.SPATIAL_DATA"

internal const val HANDS = "com.picovr.permission.HAND_TRACKING"

class LaunchActivity : SpatialLaunchActivity() {
    private val access = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Log.i("SnowRoom", "PERMISSION space="+it[SPACE]+" hands="+it[HANDS])
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val granted = checkSelfPermission(SPACE) == PackageManager.PERMISSION_GRANTED
        Log.i("SnowRoom", "ROOM_INIT permission=$granted")
        val missing = listOf(SPACE,HANDS).filter { checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty() && savedInstanceState == null) access.launch(missing.toTypedArray())
    }
}
