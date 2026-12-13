package com.alandalus.ashraf

import android.os.Bundle
import com.getcapacitor.BridgeActivity
import com.alandalus.ashraf.player.AudioPlayerPlugin

class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(AudioPlayerPlugin::class.java)
        super.onCreate(savedInstanceState)
    }
}
