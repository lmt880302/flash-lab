package com.lo.flashlab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.lo.flashlab.ui.FlashLabApp
import com.lo.flashlab.ui.FlashLabTheme

/** FLASH LAB 2.0 — digital camera flash editor. UI lives in com.lo.flashlab.ui. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FlashLabTheme {
                FlashLabApp()
            }
        }
    }
}
